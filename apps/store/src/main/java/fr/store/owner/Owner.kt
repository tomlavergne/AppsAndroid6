package fr.store.owner

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context

/**
 * Mode géré : quand le Store est propriétaire de l'appareil, il installe et désinstalle sans confirmation
 * et peut cacher des apps (celles du fabricant ou de Google), sans root. Le propriétaire est posé par adb
 * pendant la préparation du téléphone ; [release] le retire sans effacer le téléphone.
 */
object Owner {
    fun admin(ctx: Context) = ComponentName(ctx, OwnerReceiver::class.java)

    private fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)

    fun active(ctx: Context): Boolean = runCatching { dpm(ctx).isDeviceOwnerApp(ctx.packageName) }.getOrDefault(false)

    /** Cache ou montre une app : cachée, elle n'apparaît plus nulle part et ne démarre plus, ses données restent. */
    fun hide(ctx: Context, pkg: String, hidden: Boolean): Boolean {
        if (!active(ctx) || pkg == ctx.packageName) return false
        return runCatching { dpm(ctx).setApplicationHidden(admin(ctx), pkg, hidden) }.getOrDefault(false)
    }

    fun hidden(ctx: Context, pkg: String): Boolean =
        active(ctx) && runCatching { dpm(ctx).isApplicationHidden(admin(ctx), pkg) }.getOrDefault(false)

    /** Quitte le mode géré : les apps cachées réapparaissent, puis le Store redevient une app ordinaire. */
    @Suppress("DEPRECATION") // clearDeviceOwnerApp : seul moyen, pour le propriétaire, de se retirer lui-même
    fun release(ctx: Context, hiddenApps: Collection<String>) {
        if (!active(ctx)) return
        hiddenApps.forEach { hide(ctx, it, false) }
        dpm(ctx).clearDeviceOwnerApp(ctx.packageName)
    }
}
