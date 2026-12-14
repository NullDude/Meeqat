package com.meeqat.prayer.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.EgyptLocations
import com.meeqat.prayer.data.Place
import com.meeqat.prayer.data.PlacesDb
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.LocationSource
import com.meeqat.prayer.data.SavedLocation

@Composable
fun LocationScreen(vm: MainViewModel, s: AppSettings, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val snack = remember { SnackbarHostState() }
    val msg by vm.message.collectAsState()
    val busy by vm.gpsBusy.collectAsState()
    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); vm.message.value = null } }

    fun hasPermission() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    var permitted by remember { mutableStateOf(hasPermission()) }
    // Nothing here detects on its own: detection starts only from a tap on «استخدم موقعي الحالي». When that tap has
    // to pass through the system permission dialog first, the intent is kept in [pendingAuto] and the fix is asked
    // for the moment the screen is really in front again, so he never has to tap a second time. Before this the
    // callback asked for the fix while the dialog still owned the foreground, the request came back with nothing,
    // and the screen stayed busy: the second tap he had to make.
    var pendingAuto by remember { mutableStateOf(false) }
    fun startAutoFix() {
        if (!busy) vm.refreshGps(switchToGps = true)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        permitted = r.values.any { it } || hasPermission()
        if (permitted) {
            // Start it here: on phones where the dialog closes without a resume event reaching this screen, waiting
            // for that event left the tap dead. The busy guard stops the resume path from starting a second request.
            pendingAuto = false
            startAutoFix()
        } else vm.message.value = "لم يُمنح إذن الموقع. يمكنك اختيار موقعك يدويًا من القائمة."
    }
    val lifeOwner = LocalLifecycleOwner.current
    DisposableEffect(lifeOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && pendingAuto) {
                pendingAuto = false
                startAutoFix()
            }
        }
        lifeOwner.lifecycle.addObserver(observer)
        onDispose { lifeOwner.lifecycle.removeObserver(observer) }
    }
    // A deadline on the screen side as well: after this the waiting state is ended and he is told to retry, so the
    // spinner can never outlive the attempt even if the location request never answers at all.
    LaunchedEffect(busy) {
        if (busy) {
            kotlinx.coroutines.delay(com.meeqat.prayer.data.GpsLocator.TOTAL_BUDGET_MS)
            if (busy) vm.abortGps()
        }
    }
    // If the result arrives while the screen is already resumed, no resume event follows, so run it here instead.
    LaunchedEffect(pendingAuto) {
        if (pendingAuto && lifeOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            pendingAuto = false
            startAutoFix()
        }
    }

    var query by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var showCustom by rememberSaveable { mutableStateOf(false) }
    val active = s.activeLocation
    var nav by rememberSaveable { mutableStateOf<String?>(null) }          // null = all governorates, else governorate or district id
    var renaming by rememberSaveable { mutableStateOf(false) }
    val ready by produceState(PlacesDb.isLoaded) { if (!PlacesDb.isLoaded) { withContext(Dispatchers.IO) { PlacesDb.load(ctx) }; value = true } }
    val results = remember(query, ready) { if (ready) PlacesDb.search(query) else emptyList() }

    Scaffold(
        topBar = { MeeqatTopBar("الموقع", onBack) },
        snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.background
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                SectionCard("الموقع الحالي") {
                    Text(listOf(active.name, active.district, active.governorate).filter { it.isNotEmpty() }.distinct().joinToString("، "),
                        style = MaterialTheme.typography.titleMedium)
                    Text(
                        when (s.locationMode) {
                            LocationMode.DEFAULT -> "موقع افتراضي (القاهرة) حتى تختار موقعك"
                            LocationMode.MANUAL -> "اختيار يدوي (${active.source.arabicLabel})"
                            LocationMode.GPS -> "تحديد تلقائي بالـGPS"
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item {
                SectionCard("تحديد تلقائي (GPS)") {
                    Text("يُستخدم الموقع مرة واحدة عند الضغط فقط لحساب المواقيت، ويبقى على جهازك ولا يُرسل لأي جهة.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                if (hasPermission()) startAutoFix()
                                else launcher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                            },
                            enabled = !busy
                        ) { Text("استخدم موقعي الحالي") }
                        if (busy) CircularProgressIndicator(Modifier.padding(start = 12.dp).then(Modifier))
                    }
                    if (busy) Text("جارٍ تحديد موقعك…", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // A phone with its location switch off cannot produce a fix: say it here, with the switch itself.
                    if (!com.meeqat.prayer.data.GpsLocator(ctx).isLocationEnabled()) {
                        Text("خدمة الموقع (GPS) مغلقة على هذا الهاتف. شغّلها ثم أعد المحاولة.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = {
                            runCatching {
                                ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                            }
                        }) { Text("تشغيل خدمة الموقع") }
                    }
                }
            }
            if (s.locationMode == LocationMode.GPS && s.gpsLocation != null) item {
                SectionCard("اسم المكان المعروض (GPS)") {
                    Text("الاسم تقدير من قاعدة البيانات المحلية وليس تأكيدًا لاسم قريتك. المواقيت تُحسب من إحداثيات الـGPS الفعلية، وتغيير الاسم لا يغيّرها.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { renaming = true }) { Text("الاسم غير دقيق؟ اختر الاسم الصحيح (الإحداثيات تبقى كما هي)") }
                }
            }
            item {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("ابحث بالاسم: قرية أو مركز أو مدينة أو محافظة (عربي أو إنجليزي)") }
                )
            }
            if (!ready) item { Text("جاري تحميل قاعدة الأماكن…", style = MaterialTheme.typography.bodySmall) }
            else if (query.isNotBlank()) {
                if (results.isEmpty()) {
                    item {
                        Text("المكان «${query.trim()}» غير موجود في قاعدة البيانات (النجوع والعزب والتوابع الصغيرة غير مكتملة). لم نختر لك مكانًا بديلًا تلقائيًا ولم نستخدم إحداثيات تقريبية.",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    val alts = PlacesDb.suggestSimilar(query)
                    if (alts.isNotEmpty()) {
                        item { Text("أماكن بأسماء مشابهة (بدائل وليست نفس العنوان، اختر منها فقط إذا كانت مناسبة):", style = MaterialTheme.typography.titleSmall) }
                        items(alts, key = { "alt" + it.id }) { pl -> PlaceRow(pl, active) { vm.chooseManual(PlacesDb.toLocation(pl)); onBack() } }
                    }
                    item { Text("أو اختر أقرب مركز/مدينة من القوائم، أو أدخل إحداثيات المكان يدويًا من الزر بالأسفل، أو استخدم GPS.", style = MaterialTheme.typography.bodySmall) }
                }
                items(results, key = { it.id }) { pl -> PlaceRow(pl, active) { vm.chooseManual(PlacesDb.toLocation(pl)); onBack() } }
            } else {
                val cur = nav?.let { PlacesDb.get(it) }
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (cur == null) "مصر ← اختر المحافظة" else "مصر ← " + listOfNotNull(
                                PlacesDb.governorateOf(cur)?.takeIf { it.id != cur.id }?.nameAr, cur.nameAr).let { l -> if (cur.kind == 'G') cur.nameAr else l.joinToString(" ← ") },
                            Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        if (cur != null) TextButton(onClick = { nav = if (cur.kind == 'D') PlacesDb.governorateOf(cur)?.id else null }) { Text("رجوع") }
                    }
                }
                if (cur == null) {
                    items(PlacesDb.governorates(), key = { it.id }) { g ->
                        Row(Modifier.fillMaxWidth().clickable { nav = g.id }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(g.nameAr, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text("◀")
                        }
                        HorizontalDivider()
                    }
                } else if (cur.kind == 'G') {
                    item { OutlinedButton(onClick = { vm.chooseManual(PlacesDb.toLocation(cur)); onBack() }, Modifier.fillMaxWidth()) { Text("اختيار ${cur.nameAr} كلها (إحداثيات عاصمة المحافظة)") } }
                    items(PlacesDb.districts(cur.id), key = { it.id }) { d ->
                        Row(Modifier.fillMaxWidth().clickable { nav = d.id }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(d.nameAr, style = MaterialTheme.typography.titleMedium)
                                Text("${PlacesDb.places(d.id).size} مكان", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("◀")
                        }
                        HorizontalDivider()
                    }
                    val loose = PlacesDb.governorateOnlyPlaces(cur.id)
                    if (loose.isNotEmpty()) {
                        item { Text("أماكن غير مصنفة بمركز (مصدرها GeoNames، تبعيتها للمحافظة فقط)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
                        items(loose, key = { it.id }) { pl -> PlaceRow(pl, active) { vm.chooseManual(PlacesDb.toLocation(pl)); onBack() } }
                    }
                } else {
                    item { OutlinedButton(onClick = { vm.chooseManual(PlacesDb.toLocation(cur)); onBack() }, Modifier.fillMaxWidth()) { Text("اختيار ${cur.nameAr} (مركز النقطة الإدارية)") } }
                    items(PlacesDb.places(cur.id), key = { it.id }) { pl -> PlaceRow(pl, active) { vm.chooseManual(PlacesDb.toLocation(pl)); onBack() } }
                }
            }
            item {
                OutlinedButton(onClick = { showCustom = true }, modifier = Modifier.fillMaxWidth()) { Text("إدخال إحداثيات يدويًا (قرية غير مدرجة)") }
            }
        }
    }
    if (renaming) RenameDialog(onDismiss = { renaming = false }) { pl -> renaming = false; vm.renameGps(pl) }
    if (showCustom) CustomLocationDialog(onDismiss = { showCustom = false }) { loc -> showCustom = false; vm.chooseManual(loc); onBack() }
}

@Composable
private fun PlaceRow(pl: Place, active: SavedLocation, onPick: () -> Unit) {
    val selected = pl.id == active.placeId && pl.lat == active.latitude && pl.lon == active.longitude
    Row(Modifier.fillMaxWidth().clickable(onClick = onPick).padding(vertical = 10.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(pl.nameAr, style = MaterialTheme.typography.bodyLarge)
            val path = PlacesDb.path(pl)
            Text((if (path.isNotEmpty()) path + " · " else "") + PlacesDb.kindLabel(pl) + if (pl.kind == 'G') " (الإحداثيات: عاصمة المحافظة)" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (pl.kind == 'X') Text("مصدر: GeoNames (تبعية المركز مستنتجة من الموقع)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected) Text("✓", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun RenameDialog(onDismiss: () -> Unit, onPick: (Place) -> Unit) {
    var q by remember { mutableStateOf("") }
    val res = remember(q) { PlacesDb.search(q, 30) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("اختر الاسم الصحيح للعرض") },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, singleLine = true, label = { Text("اكتب اسم القرية أو المركز") })
                LazyColumn(Modifier.padding(top = 8.dp)) { items(res, key = { it.id }) { pl -> PlaceRow(pl, EgyptLocations.DEFAULT) { onPick(pl) } } }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun LocationRow(loc: SavedLocation, active: SavedLocation, onPick: () -> Unit) {
    val selected = loc.name == active.name && loc.latitude == active.latitude && loc.longitude == active.longitude
    Row(Modifier.fillMaxWidth().clickable(onClick = onPick).padding(vertical = 10.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(loc.name, style = MaterialTheme.typography.bodyLarge)
            Text(loc.governorate, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected) Text("✓", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun CustomLocationDialog(onDismiss: () -> Unit, onSave: (SavedLocation) -> Unit) {
    var name by remember { mutableStateOf("") }
    var lat by remember { mutableStateOf("") }
    var lon by remember { mutableStateOf("") }
    val latV = latinDigits(lat).trim().replace('،', '.').replace(',', '.').toDoubleOrNull()
    val lonV = latinDigits(lon).trim().replace('،', '.').replace(',', '.').toDoubleOrNull()
    val valid = latV != null && lonV != null && EgyptLocations.isInEgypt(latV, lonV)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إحداثيات يدوية") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("اسم المكان") }, singleLine = true)
                OutlinedTextField(lat, { lat = it }, label = { Text("خط العرض (مثال 30.4833)") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(lon, { lon = it }, label = { Text("خط الطول (مثال 31.5833)") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal))
                if (lat.isNotBlank() && lon.isNotBlank() && !valid) Text("الإحداثيات غير صالحة أو خارج مصر.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(SavedLocation(name.ifBlank { "موقع مخصص" }, "", latV!!, lonV!!, LocationSource.CUSTOM))
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

/** Accepts Arabic-Indic digits typed on an Arabic keyboard. */
fun latinDigits(s: String): String = buildString {
    for (c in s) { val d = Character.digit(c, 10); append(if (d >= 0) ('0' + d) else if (c == '٫') '.' else c) }
}
