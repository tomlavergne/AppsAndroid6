package fr.messages.data

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony

/** Rôle d'app SMS par défaut, sans lequel Android refuse d'écrire dans la base des messages. */
object DefaultApp {
    fun isDefault(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 29) ctx.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_SMS)
        else Telephony.Sms.getDefaultSmsPackage(ctx) == ctx.packageName

    /** Boîte de dialogue système « Utiliser Messages comme application SMS par défaut ? ». */
    fun requestIntent(ctx: Context): Intent =
        if (Build.VERSION.SDK_INT >= 29) ctx.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_SMS)
        else Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, ctx.packageName)

    /** Autorisations à demander (sous Android 6 à 9, le rôle ne les accorde pas d'office). */
    val permissions: Array<String> = buildList {
        add(Manifest.permission.READ_SMS); add(Manifest.permission.SEND_SMS); add(Manifest.permission.RECEIVE_SMS)
        add(Manifest.permission.RECEIVE_MMS); add(Manifest.permission.READ_CONTACTS); add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= 26) add(Manifest.permission.READ_PHONE_NUMBERS)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    fun missing(ctx: Context): List<String> =
        permissions.filter { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    fun canReadSms(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
}
