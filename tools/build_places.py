#!/usr/bin/env python3
"""Builds the offline places database for NOOR. See docs/LOCATIONS.md for sources, licences and method.
Usage: python3 tools/build_places.py <srcdir> [outdir]
srcdir must contain
  egypt-administrative-divisions-master/data/*.json   (open-admin-data repo; derived from OCHA COD-AB v01 / CAPMAS)
  cod/egy_admin3.geojson                               (OCHA COD-AB Egypt, CC BY-IGO, from HDX dataset cod-ab-egy)
  EG.txt                                               (GeoNames Egypt dump, CC BY 4.0)
  populated_places.geojson                             (HOT/OSM, ODbL) - used ONLY for the verification report, never copied into the DB
Outputs (outdir, default app/src/main/assets): egypt_places.tsv and egypt_admin3_shapes.bin
TSV columns: kind id parent_id name_ar name_en lat lon aliases source source_id raw_name
  kind: G governorate, D district (markaz/city/qism), V village or city quarter (COD admin3, called shiyakha in the repo),
        X supplementary GeoNames place (parent inferred from COD boundaries, flagged as inferred)
Re-run with newer source files to update the database.
"""
import json, math, re, sys, collections, os, struct
src = sys.argv[1]; out = sys.argv[2] if len(sys.argv) > 2 else 'app/src/main/assets'
os.makedirs(out, exist_ok=True)
R = os.path.join(src, 'egypt-administrative-divisions-master/data')
G = json.load(open(R + '/all-governorate.json')); D = json.load(open(R + '/all-district.json')); S = json.load(open(R + '/all-shiyakha.json'))
COD = json.load(open(os.path.join(src, 'cod/egy_admin3.geojson')))['features']
AR = re.compile('[\u0600-\u06ff]')
def nrm(s):
    s = s.strip().lower()
    for a, b in (('أ','ا'),('إ','ا'),('آ','ا'),('ٱ','ا'),('ى','ي'),('ة','ه'),('ؤ','و'),('ئ','ي')): s = s.replace(a, b)
    s = re.sub('[\u064b-\u0652\u0640]', '', s)
    return re.sub(r'[^0-9a-z\u0600-\u06ff]', '', s)
PREFIX = ['كفر','ميت','بني','أولاد','اولاد','شبرا','بساتين','تل','منية','نجع','عزبة','أبو','ابو','أم','ام','دير','سيدي','بير','قهلة','برج','كوم','ناصر','عرب','قرية','مدينة','قسم','شياخة','الشياخة']
def split_glued(n):
    if ' ' in n: return n
    t = re.sub(r'(?<=[\u0621-\u064a]{2})(?=ال[\u0621-\u064a]{2})', ' ', n)
    parts = t.split(' '); first = parts[0]
    for p in PREFIX:
        if first.startswith(p) and len(first) - len(p) >= 2 and first != p:
            parts[0] = p + ' ' + first[len(p):]; break
    return ' '.join(parts)
def km(a, b, c, d): return math.hypot((a - c) * 111.0, (b - d) * 111.0 * math.cos(math.radians(a)))
stats = collections.Counter()

# ---- COD polygons: simplify (Douglas-Peucker) + containment index
def dp(pts, tol):
    if len(pts) < 5: return pts
    keep = [False] * len(pts); keep[0] = keep[-1] = True; st = [(0, len(pts) - 1)]
    while st:
        a, b = st.pop(); ax, ay = pts[a]; bx, by = pts[b]; dx, dy = bx - ax, by - ay; L = dx * dx + dy * dy; md = -1; mi = -1
        for i in range(a + 1, b):
            px, py = pts[i]
            if L == 0: d = (px - ax) ** 2 + (py - ay) ** 2
            else:
                t = max(0, min(1, ((px - ax) * dx + (py - ay) * dy) / L)); d = (px - ax - t * dx) ** 2 + (py - ay - t * dy) ** 2
            if d > md: md = d; mi = i
        if md > tol * tol: keep[mi] = True; st.append((a, mi)); st.append((mi, b))
    r = [p for p, k in zip(pts, keep) if k]
    return r if len(r) >= 4 else pts
def inside(x, y, polys):
    c = False
    for ring in polys:
        j = len(ring) - 1
        for i in range(len(ring)):
            xi, yi = ring[i]; xj, yj = ring[j]
            if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / (yj - yi) + xi: c = not c
            j = i
    return c
shapes = []   # (pcode, [rings as lists of (x,y)], bbox)
for f in COD:
    g = f['geometry']; polys = g['coordinates'] if g['type'] == 'MultiPolygon' else [g['coordinates']]
    for poly in polys:
        rings = [dp([(p[0], p[1]) for p in ring], 0.0007) for ring in poly]
        xs = [p[0] for p in rings[0]]; ys = [p[1] for p in rings[0]]
        shapes.append((f['properties']['adm3_pcode'], rings, (min(xs), min(ys), max(xs), max(ys))))
def zz(n): return (n << 1) ^ (n >> 63)
def varint(n, buf):
    while True:
        b = n & 0x7f; n >>= 7
        if n: buf.append(b | 0x80)
        else: buf.append(b); break
buf = bytearray(b'NSH1'); buf += struct.pack('>I', len(shapes))
for pc, rings, bb in shapes:
    e = pc.encode(); buf.append(len(e)); buf += e; buf.append(len(rings))
    for r in rings:
        varint(len(r), buf); px = py = 0
        for x, y in r:
            ix, iy = round(x * 1e5), round(y * 1e5); varint(zz(ix - px), buf); varint(zz(iy - py), buf); px, py = ix, iy
open(out + '/egypt_admin3_shapes.bin', 'wb').write(buf)
stats['shape_parts'] = len(shapes); stats['shapes_bytes'] = len(buf)
cell = collections.defaultdict(list)
for sp in shapes:
    bb = sp[2]
    for cx in range(int(bb[0] * 10), int(bb[2] * 10) + 1):
        for cy in range(int(bb[1] * 10), int(bb[3] * 10) + 1): cell[(cx, cy)].append(sp)
def containing(la, lo):
    for pc, rings, bb in cell.get((int(lo * 10), int(la * 10)), []):
        if bb[0] <= lo <= bb[2] and bb[1] <= la <= bb[3] and inside(lo, la, rings): return pc
    return None

rows = []
ADM_G = {'01':'EG12','02':'EG31','03':'EG18','04':'EG23','05':'EG16','06':'EG02','07':'EG19','08':'EG21','09':'EG17','10':'EG24','11':'EG01','12':'EG14','13':'EG32','14':'EG13','15':'EG04','16':'EG28','17':'EG25','18':'EG22','19':'EG03','20':'EG11','21':'EG15','22':'EG33','23':'EG27','24':'EG26','26':'EG35','27':'EG34','28':'EG29'}
_cap = {}
for _l in open(src + '/EG.txt', encoding='utf8'):
    _g = _l.rstrip('\n').split('\t')
    if _g[7] in ('PPLA', 'PPLC') and _g[10] in ADM_G:
        _pop = int(_g[14] or 0)
        if ADM_G[_g[10]] not in _cap or _pop > _cap[ADM_G[_g[10]]][0]: _cap[ADM_G[_g[10]]] = (_pop, _g[0], _g[4], _g[5])
stats['governorates_with_geonames_capital_point'] = len(_cap)
gcap = {}
for g in G:
    c = _cap.get(g['id'])
    la, lo, srcnote = (c[2], c[3], 'COD-AB; coordinates = GeoNames administrative capital gn:' + c[1]) if c else (g['geo']['lat'], g['geo']['lon'], 'COD-AB centroid')
    gcap[g['id']] = (la, lo, srcnote)
for g in G: rows.append(('G', g['id'], '', g['name']['local'], g['name']['en'], gcap[g['id']][0], gcap[g['id']][1], ','.join(sorted({nrm(x) for x in ['مدينة الاسكندرية', 'اسكندرية', 'alex'] } if g['id'] == 'EG02' else [])), gcap[g['id']][2], g['id'], ''))
dgov = {}
# Curated search aliases (common names that differ from the official COD unit name). Search spellings only.
CURATED = {'EG2106': ['الهرم', 'هرم', 'haram', 'alharam', 'giza pyramids'], 'EG02': ['مدينة الاسكندرية', 'اسكندرية', 'الاسكندريه', 'alex'],
           'EG0126': ['مدينة نصر', 'nasr city', 'madinet nasr'], 'EG0127': ['مدينة نصر', 'nasr city', 'madinet nasr'],
           'EG2107': ['مدينة 6 اكتوبر', 'مدينة السادس من اكتوبر', '6 october city', 'sixth of october'], 'EG2121': ['مدينة 6 اكتوبر', '6 october city']}
def split_unit(n):
    t = re.sub(r'^(قسم|مركز|مدينة|مدينه)(?=\S)', r'\1 ', n)
    t = re.sub(r'(?<=ثان)(?=[\u0621-\u064a])', ' ', t)
    t = re.sub(r'(?<=[\u0621-\u064a]{3})(?=ال[\u0621-\u064a]{2})', ' ', t)
    t = re.sub(r'(?<=مصر)(?=الجديدة|القديمة)', ' ', t)
    t = re.sub(r'(?<=مدينة)(?=نصر)', ' ', t)
    t = re.sub(r'(?<=الواحات)(?=البحرية)', ' ', t)
    return t
def core(n): return re.sub('^(قسم|مركز|مدينه|مدينة|اول|ثان|ثالث|رابع)+', '', nrm(re.sub(r'^(قسم|مركز)\\s*(اول|أول|ثان|ثالث|رابع)?\\s*', '', n)))
kids_city = collections.defaultdict(list)
for s_ in S:
    if s_['name']['local'].replace('ه', 'ة').startswith('مدينة') and not s_['name']['local'].startswith('مدينة نصر'): kids_city[s_['parent']['id']].append(s_)
for d in D:
    dgov[d['id']] = d['parent']['id']
    nm = split_unit(d['name']['local'])
    dla, dlo, dsrc = d['geo']['lat'], d['geo']['lon'], 'COD-AB'
    dc = core(d['name']['local'])
    cands = [c for c in kids_city.get(d['id'], []) if len(dc) >= 3 and (dc in core(c['name']['local']) or core(c['name']['local']) in dc)]
    if len(cands) == 1:     # selecting this unit uses its city entry's point (a markaz/qism centroid can be tens of km from the city)
        dla, dlo, dsrc = cands[0]['geo']['lat'], cands[0]['geo']['lon'], 'COD-AB; coordinates = city entry ' + cands[0]['id']; stats['district_points_replaced_by_city_entry'] += 1
    al = {nrm(d['name']['local']), nrm(nm), nrm(d['name']['en'] or '')} | {nrm(x) for x in CURATED.get(d['id'], [])}
    al.discard('')
    rows.append(('D', d['id'], d['parent']['id'], nm, d['name']['en'], dla, dlo, ','.join(sorted(al)), dsrc, d['id'], d['name']['local']))
# ---- GeoNames (P = populated place). Kept raw: geonameid, name, asciiname.
gn = [l.rstrip('\n').split('\t') for l in open(src + '/EG.txt', encoding='utf8')]
gnp = [dict(id=g[0], raw=g[1], ascii=g[2], alts=[a for a in g[3].split(',') if a], lat=float(g[4]), lon=float(g[5]), adm1=g[10]) for g in gn if g[6] == 'P']
for e in gnp:
    e['ar'] = [a for a in e['alts'] if AR.search(a)]
grid = collections.defaultdict(list)
for e in gnp: grid[(int(e['lat'] * 20), int(e['lon'] * 20))].append(e)
def near_gn(la, lo, r):
    k = (int(la * 20), int(lo * 20))
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for e in grid.get((k[0] + dx, k[1] + dy), []):
                if km(la, lo, e['lat'], e['lon']) <= r: yield e
# alias-only links: ANY GeoNames feature (e.g. wadi, station) within 1.5 km that shares the distinctive last word of the English name.
# They add search spellings only; they never create or merge places.
gall = [dict(id=g[0], ascii=g[2], raw=g[1], alts=[a for a in g[3].split(',') if a], lat=float(g[4]), lon=float(g[5])) for g in gn]
gagrid = collections.defaultdict(list)
for e in gall: gagrid[(int(e['lat'] * 20), int(e['lon'] * 20))].append(e)
def last_tok(s):
    t = re.split(r'[^a-z]+', (s or '').lower().replace("'", '').replace('`', ''));  t = [x for x in t if x]
    return t[-1] if t else ''
used = set(); v_by_id = {}
for s in S:
    la, lo = float(s['geo']['lat']), float(s['geo']['lon']); raw = s['name']['local']; n = nrm(raw)
    fixed = None; gnid = ''; al = {nrm(raw), nrm(s['name']['en'] or '')}
    for e in near_gn(la, lo, 3.0):                       # exact normalised-name match only, within 3 km, and unique candidate rule below
        hit = [a for a in e['ar'] if nrm(a) == n]
        if hit:
            if ' ' in hit[0].strip(): fixed = fixed or hit[0].strip()
            gnid = gnid or e['id']; used.add(e['id'])
            for x in e['alts'] + [e['raw'], e['ascii']]: al.add(nrm(x))
            stats['repo_entries_linked_to_geonames'] += 1; break
    lt = last_tok(s['name']['en'])
    if len(lt) >= 4:
        k = (int(la * 20), int(lo * 20))
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                for e in gagrid.get((k[0] + dx, k[1] + dy), []):
                    if km(la, lo, e['lat'], e['lon']) <= 1.5 and last_tok(e['ascii']) == lt:
                        for x in e['alts'] + [e['raw'], e['ascii']]: al.add(nrm(x))
                        stats['alias_links_from_geonames_features'] += 1
    if fixed: stats['name_repaired_from_geonames'] += 1
    else:
        fixed = split_glued(raw); stats['name_repaired_by_rule' if fixed != raw else 'name_left_as_is'] += 1
    al.add(nrm(fixed)); al.discard('')
    rows.append(('V', s['id'], s['parent']['id'], fixed, s['name']['en'] or '', s['geo']['lat'], s['geo']['lon'], ','.join(sorted(al)), 'COD-AB' + ('+GeoNames' if gnid else ''), s['id'] + ('|gn:' + gnid if gnid else ''), raw))
    v_by_id[s['id']] = (la, lo, s)
# GeoNames admin1 -> COD governorate (GeoNames admin1CodesASCII): fixed table
ADM = {'01':'EG12','02':'EG31','03':'EG18','04':'EG23','05':'EG16','06':'EG02','07':'EG19','08':'EG21','09':'EG17','10':'EG24','11':'EG01','12':'EG14','13':'EG32','14':'EG13','15':'EG04','16':'EG28','17':'EG25','18':'EG22','19':'EG03','20':'EG11','21':'EG15','22':'EG33','23':'EG27','24':'EG26','26':'EG35','27':'EG34','28':'EG29'}
vgrid = collections.defaultdict(list)
for i, (la, lo, s) in v_by_id.items(): vgrid[(int(la * 20), int(lo * 20))].append((la, lo, s))
def nearest_v(la, lo, maxkm):
    best = None; k = (int(la * 20), int(lo * 20)); r = int(maxkm / 5) + 1
    for dx in range(-r, r + 1):
        for dy in range(-r, r + 1):
            for v in vgrid.get((k[0] + dx, k[1] + dy), []):
                d = km(la, lo, v[0], v[1])
                if d <= maxkm and (best is None or d < best[0]): best = (d, v)
    return best
vnames = collections.defaultdict(list)
for r in rows:
    if r[0] == 'V': vnames[nrm(r[3])].append((float(r[5]), float(r[6])))
gnames = collections.defaultdict(list); added = 0
pc2 = {s['id']: s for s in S}
for e in gnp:
    if e['id'] in used: continue
    if not e['ar']: stats['gn_skipped_no_arabic_name'] += 1; continue
    ar = e['ar'][0].strip(); n = nrm(ar)
    if e['adm1'] not in ADM: stats['gn_skipped_unknown_admin1'] += 1; continue
    gov = ADM[e['adm1']]
    if any(km(e['lat'], e['lon'], a, b) < 3.0 for a, b in vnames.get(n, [])): stats['gn_same_name_within_3km_of_cod_entry_linked_not_added'] += 1; continue
    if any(km(e['lat'], e['lon'], a, b) < 1.5 for a, b in gnames.get(n, [])): stats['gn_duplicate_of_other_geonames'] += 1; continue
    # parent: COD admin3 polygon containing the point, else nearest COD entry within 3 km; governorate must agree with GeoNames admin1
    parent = None; how = ''
    pcx = containing(e['lat'], e['lon'])
    if pcx and pc2[pcx]['ancestors'][0]['id'] == gov: parent = pc2[pcx]['parent']['id']; how = 'inside COD boundary'
    else:
        b = nearest_v(e['lat'], e['lon'], 3.0)
        if b and b[1][2]['ancestors'][0]['id'] == gov: parent = b[1][2]['parent']['id']; how = 'nearest COD entry'
    if parent is None: parent = gov; how = 'governorate only'
    stats['gn_added_parent_' + how.replace(' ', '_')] += 1
    gnames[n].append((e['lat'], e['lon']))
    al = {nrm(x) for x in e['alts'] + [e['raw'], e['ascii']]}; al.discard('')
    rows.append(('X', 'GN' + e['id'], parent, ar, e['ascii'], '%.5f' % e['lat'], '%.5f' % e['lon'], ','.join(sorted(al)), 'GeoNames (parent inferred: ' + how + ')', 'gn:' + e['id'], e['raw']))
    added += 1
stats['gn_added_total'] = added
with open(out + '/egypt_places.tsv', 'w', encoding='utf8') as f:
    for r in rows: f.write('\t'.join(str(x) for x in r) + '\n')
# ---- OSM: verification report only
osm = [(f['properties'].get('name_ar') or f['properties'].get('name') or '', f['geometry']['coordinates'][::-1])
       for f in json.load(open(src + '/populated_places.geojson'))['features']
       if f['geometry']['type'] == 'Point' and f['properties'].get('place') in ('village', 'town', 'city', 'hamlet')]
ok = tot = 0
for nm, (la, lo) in osm:
    if not AR.search(nm): continue
    tot += 1; n = nrm(nm)
    if any(km(la, lo, a, b) < 3 for a, b in vnames.get(n, [])) or any(km(la, lo, a, b) < 3 for a, b in gnames.get(n, [])): ok += 1
stats['osm_verification_arabic_named_points'] = tot; stats['osm_points_found_in_db_same_name_within_3km'] = ok
inside_own = sum(1 for r in rows if r[0] == 'V' and containing(float(r[5]), float(r[6])) == r[1]); stats['v_centroid_inside_own_cod_polygon'] = inside_own
print(json.dumps(dict(stats), ensure_ascii=False, indent=1)); print(len(rows), 'rows', os.path.getsize(out + '/egypt_places.tsv'), 'bytes', collections.Counter(r[0] for r in rows))
