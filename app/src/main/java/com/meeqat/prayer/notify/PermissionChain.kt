package com.meeqat.prayer.notify

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * The three permissions the app needs to work, in the order they are asked for.
 *
 * The vendor «background work» screen used to be a fourth step. It is gone: no Android API reports whether that
 * switch is on, the vendor activity behind it is missing on many phones, and a step whose state cannot be read can
 * only lie about being granted. The battery exemption below is the part that can be read, and it is asked with the
 * system's own direct request window.
 *
 * Each one carries its own state. The old first-run dialog had a single counter for the whole ask, so granting
 * notifications silenced the rest and deferring brought everything back: a permission already granted must never
 * suppress one that is not, and a permission put off must not hold back the others.
 */
enum class PermissionStep(val title: String, val body: String, val action: String) {
    NOTIFICATIONS(
        "الإشعارات",
        "ليصلك الأذان والتذكير في وقتهما، وليظهر لك شريط الصلاة القادمة.",
        "السماح بالإشعارات"
    ),
    BATTERY(
        "استثناء البطارية",
        "اسمح لميقات بتجاوز توفير الطاقة، وإلا قد يؤجّل الهاتف التنبيه أو يمنعه.",
        "فتح إعدادات البطارية"
    ),
    DND(
        "وضع عدم الإزعاج",
        "ليصلك صوت الأذان حتى ووضع عدم الإزعاج مفعّل.",
        "فتح إعدادات عدم الإزعاج"
    )
}

/**
 * Per-permission state that outlives the process: one counter of app opens, and for each permission the open at which
 * it may be asked again. Stored in SharedPreferences, so a restart changes nothing.
 */
object PermissionChain {

    private const val PREFS = "meeqat_permissions"
    private const val KEY_OPENS = "opens"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    internal fun deferKey(step: PermissionStep) = "defer_" + step.name
    fun opens(ctx: Context): Int = prefs(ctx).getInt(KEY_OPENS, 0)

    /** Counts one app open. Called once per process, not per recomposition. */
    fun countOpen(ctx: Context) {
        prefs(ctx).edit().putInt(KEY_OPENS, opens(ctx) + 1).apply()
    }

    /** The open at which [step] may be asked again; 0 means "ask at once". */
    fun deferredUntil(ctx: Context, step: PermissionStep): Int = prefs(ctx).getInt(deferKey(step), 0)

    /** Puts this one permission off for two more opens, and only this one. */
    fun defer(ctx: Context, step: PermissionStep) {
        prefs(ctx).edit().putInt(deferKey(step), opens(ctx) + 2).apply()
    }

    fun isGranted(ctx: Context, step: PermissionStep): Boolean = when (step) {
        PermissionStep.NOTIFICATIONS ->
            NotificationHelper.canPost(ctx) &&
                (Build.VERSION.SDK_INT < 31 || AlarmScheduler(ctx).canScheduleExact())
        PermissionStep.BATTERY ->
            (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.isIgnoringBatteryOptimizations(ctx.packageName) == true
        PermissionStep.DND ->
            ctx.getSystemService(android.app.NotificationManager::class.java)
                ?.isNotificationPolicyAccessGranted == true
    }

    /** True while this permission is owed and not put off: the page asks for it now. */
    fun isDue(ctx: Context, step: PermissionStep): Boolean =
        !isGranted(ctx, step) && opens(ctx) >= deferredUntil(ctx, step)

    /** The next permission the page should ask for, or null when nothing is owed. */
    fun nextDue(ctx: Context): PermissionStep? = PermissionStep.values().firstOrNull { isDue(ctx, it) }

    /** How many permissions are still owed, granted ones excluded: what the progress line counts. */
    fun owedCount(ctx: Context): Int = PermissionStep.values().count { !isGranted(ctx, it) }

    /** The index of [step] among the owed ones, for «٢ من ٤». */
    fun positionAmongOwed(ctx: Context, step: PermissionStep): Pair<Int, Int> {
        val owed = PermissionStep.values().filter { !isGranted(ctx, it) }
        return (owed.indexOf(step) + 1) to owed.size
    }

    fun hasLocationPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

    /**
     * Opens the screen that grants [step] where that is a screen at all. Notifications go through the system dialog
     * and are started by the caller, which owns the launcher. Returns true when a screen was really started, so a tap
     * with no reaction cannot happen quietly.
     */
    fun openSettingsFor(ctx: Context, step: PermissionStep): Boolean {
        for (i in intentsFor(ctx, step)) {
            val ok = runCatching {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                true
            }.getOrDefault(false)
            DiagLog.add(ctx, "perm_open", "step=" + step.name + " target=" + (i.component?.flattenToShortString() ?: i.action) + " ok=$ok")
            if (ok) return true
        }
        return false
    }

    /**
     * The screens that grant [step], in the order they are tried. Every step here has a state the system reports;
     * a screen is only offered because reading it back afterwards is possible.
     */
    internal fun intentsFor(ctx: Context, step: PermissionStep): List<Intent> = when (step) {
        PermissionStep.NOTIFICATIONS -> listOf(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName),
            appDetails(ctx)
        )
        PermissionStep.BATTERY -> listOf(
            // The system's own request window first: one switch, and the result is read back at once. Several ROMs
            // have no activity behind it, so the list and then the app's page follow rather than a dead tap.
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            appDetails(ctx)
        )
        PermissionStep.DND -> listOf(
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
            appDetails(ctx)
        )
    }

    private fun appDetails(ctx: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
}
