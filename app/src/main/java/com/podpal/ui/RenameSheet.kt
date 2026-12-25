package com.podpal.ui

import android.content.Context
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.podpal.R

/** Rename sheet built from PodPal's own cards and colours, so it matches light and dark mode. */
object RenameSheet {

    fun show(
        activity: AppCompatActivity,
        current: String,
        onSave: (String?) -> Unit,
        onReset: () -> Unit,
    ) {
        val sheet = BottomSheetDialog(activity)
        val view = activity.layoutInflater.inflate(R.layout.dialog_rename_sheet, null)
        sheet.setContentView(view)

        val input = view.findViewById<EditText>(R.id.inputName)
        val save = view.findViewById<MaterialButton>(R.id.btnRenameSave)
        val reset = view.findViewById<MaterialButton>(R.id.btnRenameReset)
        val cancel = view.findViewById<MaterialButton>(R.id.btnRenameCancel)

        input.setText(current)
        input.setSelection(input.text.length)
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                save.performClick()
                true
            } else {
                false
            }
        }

        save.setOnClickListener {
            Haptics.tap(it)
            onSave(input.text?.toString())
            sheet.dismiss()
        }
        reset.setOnClickListener {
            Haptics.tap(it)
            onReset()
            sheet.dismiss()
        }
        cancel.setOnClickListener {
            Haptics.tap(it)
            sheet.dismiss()
        }

        sheet.setOnShowListener {
            sheet.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            input.requestFocus()
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
        sheet.show()
    }
}
