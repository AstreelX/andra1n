package net.astreel.andra1n.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import androidx.core.content.ContextCompat
import net.astreel.andra1n.R
import net.astreel.andra1n.core.BinaryManager
import net.astreel.andra1n.core.ChipCompatibility
import net.astreel.andra1n.core.DetectedDevice
import net.astreel.andra1n.core.PresetBinary
import net.astreel.andra1n.databinding.DialogChipDetectedBinding
import net.astreel.andra1n.databinding.ItemChipToolBinding

/**
 * Окно «обнаружен чип»:
 *  - один подходящий инструмент — выбирается автоматически без окна;
 *  - несколько — список подходящих, окно нельзя закрыть, пока не выбран один из них;
 *  - ни одного — сообщение с кнопкой закрытия.
 * Возвращает true, если окно было показано.
 */
object ChipDetectedDialog {

    fun show(
        context: Context,
        detected: DetectedDevice,
        binaryManager: BinaryManager,
        onSelectPreset: (PresetBinary) -> Unit,
        onDownloadPreset: (PresetBinary) -> Unit
    ): Boolean {
        val presets = ChipCompatibility.supportedPresets(detected.cpidHex).orEmpty()
        val status = binaryManager.getStatus()

        if (presets.size == 1) {
            val preset = presets.first()
            if (binaryManager.isPresetDownloaded(preset)) {
                if (status.activePreset != preset) onSelectPreset(preset)
            } else {
                onDownloadPreset(preset)
            }
            return false
        }

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val binding = DialogChipDetectedBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }

        val chipRaw = detected.chipName
        val chipLabel = when {
            chipRaw == null -> "Apple"
            chipRaw.startsWith("A") && !chipRaw.startsWith("Apple") -> "Apple $chipRaw"
            else -> chipRaw
        }

        binding.tvChipDialogTitle.text = context.getString(R.string.dlg_chip_detected_title, chipLabel)

        if (presets.isEmpty()) {
            binding.tvChipDialogSubtitle.visibility = View.GONE
            binding.containerChipTools.visibility = View.GONE
            binding.tvChipDialogEmpty.visibility = View.VISIBLE
            binding.tvChipDialogEmpty.text = context.getString(R.string.dlg_chip_detected_no_tools, chipLabel)
            binding.btnChipDialogClose.visibility = View.VISIBLE
            binding.btnChipDialogClose.setOnClickListener { dialog.dismiss() }
            dialog.setCancelable(true)
            dialog.setCanceledOnTouchOutside(true)
        } else {
            binding.tvChipDialogSubtitle.text = context.getString(R.string.chip_dialog_subtitle_supported)
            binding.btnChipDialogClose.visibility = View.GONE
            binding.tvChipDialogEmpty.visibility = View.GONE
            val inflater = LayoutInflater.from(context)
            val marginPx = (6 * context.resources.displayMetrics.density).toInt()
            presets.forEachIndexed { index, preset ->
                val row = ItemChipToolBinding.inflate(inflater, binding.containerChipTools, false)
                row.tvToolName.text = preset.displayTitle
                row.tvToolDesc.setText(descriptionRes(preset))

                val isActive = status.activePreset == preset
                val isDownloaded = binaryManager.isPresetDownloaded(preset)
                when {
                    isActive -> {
                        row.tvToolBadge.text = context.getString(R.string.sheet_badge_active)
                        row.tvToolBadge.setTextColor(ContextCompat.getColor(context, R.color.accent_green))
                    }
                    isDownloaded -> {
                        row.tvToolBadge.text = context.getString(R.string.sheet_badge_ready)
                        row.tvToolBadge.setTextColor(ContextCompat.getColor(context, R.color.accent_blue))
                    }
                    else -> {
                        row.tvToolBadge.text = context.getString(R.string.sheet_badge_download)
                        row.tvToolBadge.setTextColor(ContextCompat.getColor(context, R.color.accent_amber))
                    }
                }

                if (index > 0) {
                    (row.root.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                        lp.topMargin = marginPx
                        row.root.layoutParams = lp
                    }
                }

                row.root.setOnClickListener {
                    dialog.dismiss()
                    if (isDownloaded) onSelectPreset(preset) else onDownloadPreset(preset)
                }
                row.root.setOnLongClickListener {
                    dialog.dismiss()
                    onDownloadPreset(preset)
                    true
                }
                binding.containerChipTools.addView(row.root)
            }
            // Пока пользователь не выбрал подходящий бинарник, окно не закрывается.
            dialog.setCancelable(false)
            dialog.setCanceledOnTouchOutside(false)
        }

        dialog.show()
        return true
    }

    private fun descriptionRes(preset: PresetBinary): Int = when (preset) {
        PresetBinary.PRIMEPWN -> R.string.sheet_desc_primepwn
        PresetBinary.A6BARKING -> R.string.sheet_desc_a6barking
        PresetBinary.GASTER -> R.string.sheet_desc_gaster
        PresetBinary.CHECKRA1N -> R.string.sheet_desc_checkra1n
        PresetBinary.PALERA1N -> R.string.sheet_desc_palera1n
    }
}
