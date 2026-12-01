package fr.spotmarine.ui

import android.view.View
import android.view.ViewGroup
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/**
 * Tiroir Material avec poignée : s'ouvre à mi-hauteur, se tire vers le haut pour passer en plein écran,
 * vers le bas pour se fermer.
 */
open class FullScreenSheet : BottomSheetDialogFragment() {
    override fun onStart() {
        super.onStart()
        val d = dialog as? BottomSheetDialog ?: return
        val sheet = d.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        sheet.layoutParams = sheet.layoutParams.apply { height = ViewGroup.LayoutParams.MATCH_PARENT }
        d.behavior.apply {
            isFitToContents = true
            skipCollapsed = false
            peekHeight = (resources.displayMetrics.heightPixels * 0.6).toInt()
            if (state != BottomSheetBehavior.STATE_EXPANDED) state = BottomSheetBehavior.STATE_COLLAPSED
        }
    }
}
