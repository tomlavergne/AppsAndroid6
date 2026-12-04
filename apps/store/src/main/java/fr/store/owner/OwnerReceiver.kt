package fr.store.owner

import android.app.admin.DeviceAdminReceiver

/**
 * Récepteur d'administration : il fait du Store le propriétaire de l'appareil (Device Owner), posé par adb
 * sur un téléphone préparé : `dpm set-device-owner fr.store/.owner.OwnerReceiver`. Voir [Owner].
 */
class OwnerReceiver : DeviceAdminReceiver()
