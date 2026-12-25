package com.podpal.ui

import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.podpal.R

/** Confirmation sheet built from PodPal's own cards and colours, so it matches light and dark mode. */
object ConfirmSheet {

    fun show(
        activity: AppCompatActivity,
        title: String,
        message: String,
        confirmText: String,
        onConfirm: () -> Unit,
    ) {
        val sheet = BottomSheetDialog(activity)
        val view = activity.layoutInflater.inflate(R.layout.dialog_confirm_sheet, null)
        sheet.setContentView(view)

        view.findViewById<TextView>(R.id.tvConfirmTitle).text = title
        view.findViewById<TextView>(R.id.tvConfirmMessage).text = message
        val cancel = view.findViewById<MaterialButton>(R.id.btnConfirmCancel)
        val confirm = view.findViewById<MaterialButton>(R.id.btnConfirmAction)
        confirm.text = confirmText

        cancel.setOnClickListener {
            Haptics.tap(it)
            sheet.dismiss()
        }
        confirm.setOnClickListener {
            Haptics.tap(it)
            onConfirm()
            sheet.dismiss()
        }
        sheet.show()
    }
}
