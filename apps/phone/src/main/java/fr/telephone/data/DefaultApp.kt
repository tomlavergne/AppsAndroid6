package fr.telephone.data

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager

/** Rôle de composeur par défaut, sans lequel Android n'affiche pas l'écran d'appel de l'app. */
object DefaultApp {
    fun isDefault(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 29) ctx.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_DIALER)
        else ctx.getSystemService(TelecomManager::class.java).defaultDialerPackage == ctx.packageName

    /** Boîte de dialogue système « Utiliser Téléphone comme application de téléphone par défaut ? ». */
    fun requestIntent(ctx: Context): Intent =
        if (Build.VERSION.SDK_INT >= 29) ctx.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_DIALER)
        else Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
            .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, ctx.packageName)

    /** Autorisations à demander (sous Android 6 à 9, le rôle ne les accorde pas toutes). */
    val permissions: Array<String> = buildList {
        add(Manifest.permission.CALL_PHONE); add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.READ_CALL_LOG); add(Manifest.permission.WRITE_CALL_LOG)
        add(Manifest.permission.READ_CONTACTS)
        if (Build.VERSION.SDK_INT >= 26) { add(Manifest.permission.READ_PHONE_NUMBERS); add(Manifest.permission.ANSWER_PHONE_CALLS) }
        if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    fun missing(ctx: Context): List<String> =
        permissions.filter { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    fun canReadLog(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED
}
