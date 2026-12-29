package net.astreel.andra1n.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.view.WindowManager
import net.astreel.andra1n.databinding.DialogAppMessageBinding

/**
 * Диалог в стиле приложения (тёмная карточка, моноширинный шрифт, кнопки как в основном UI).
 */
object AppDialog {

    fun show(
        context: Context,
        title: String,
        message: String,
        positiveText: String? = null,
        onPositive: (() -> Unit)? = null,
        neutralText: String? = null,
        onNeutral: (() -> Unit)? = null,
        negativeText: String? = null,
        onNegative: (() -> Unit)? = null,
        cancelable: Boolean = true
    ): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val binding = DialogAppMessageBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }

        binding.tvDialogTitle.text = title
        binding.tvDialogMessage.text = message

        fun bind(button: View, text: String?, action: (() -> Unit)?) {
            if (text == null) {
                button.visibility = View.GONE
            } else {
                button.visibility = View.VISIBLE
                (button as android.widget.TextView).text = text
                button.setOnClickListener {
                    dialog.dismiss()
                    action?.invoke()
                }
            }
        }
        bind(binding.btnDialogPositive, positiveText, onPositive)
        bind(binding.btnDialogNeutral, neutralText, onNeutral)
        bind(binding.btnDialogNegative, negativeText, onNegative)

        dialog.setCancelable(cancelable)
        dialog.setCanceledOnTouchOutside(cancelable)
        dialog.show()
        return dialog
    }
}
