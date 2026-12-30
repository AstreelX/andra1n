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
import android.widget.TextView
import androidx.core.content.ContextCompat
import net.astreel.andra1n.R
import net.astreel.andra1n.core.BinaryManager
import net.astreel.andra1n.core.ChipCompatibility
import net.astreel.andra1n.core.PresetBinary
import net.astreel.andra1n.databinding.DialogBinarySheetBinding

/**
 * iOS-style Action Sheet для выбора, скачивания (или перекачки долгим нажатием)
 * встроенных ARM64-пресетов и импорта локального файла.
 */
object BinarySheetDialog {

    fun show(
        context: Context,
        binaryManager: BinaryManager,
        connectedCpid: String? = null,
        onSelectPreset: (PresetBinary) -> Unit,
        onDownloadPreset: (PresetBinary) -> Unit,
        onPickLocalFile: () -> Unit
    ) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val binding = DialogBinarySheetBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            attributes = attributes.apply {
                windowAnimations = android.R.style.Animation_InputMethod
            }
        }

        val status = binaryManager.getStatus()

        fun bindPresetRow(row: View, badge: TextView, preset: PresetBinary) {
            val isActive = status.activePreset == preset
            val isDownloaded = binaryManager.isPresetDownloaded(preset)
            val incompatible = ChipCompatibility.isSupported(preset.toolType, connectedCpid) == false

            if (incompatible) {
                badge.text = context.getString(R.string.sheet_badge_incompatible)
                badge.setTextColor(ContextCompat.getColor(context, R.color.text_muted))
                row.alpha = 0.35f
                row.isClickable = false
                row.isFocusable = false
                row.setOnClickListener(null)
                row.setOnLongClickListener(null)
                return
            }
            row.alpha = 1.0f

            when {
                isActive -> {
                    badge.text = context.getString(R.string.sheet_badge_active)
                    badge.setTextColor(ContextCompat.getColor(context, R.color.accent_green))
                }
                isDownloaded -> {
                    badge.text = context.getString(R.string.sheet_badge_ready)
                    badge.setTextColor(ContextCompat.getColor(context, R.color.accent_blue))
                }
                else -> {
                    badge.text = context.getString(R.string.sheet_badge_download)
                    badge.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                }
            }

            row.setOnClickListener {
                dialog.dismiss()
                if (isDownloaded) {
                    onSelectPreset(preset)
                } else {
                    onDownloadPreset(preset)
                }
            }

            row.setOnLongClickListener {
                dialog.dismiss()
                onDownloadPreset(preset)
                true
            }
        }

        bindPresetRow(binding.itemPresetPrimepwn, binding.tvBadgePrimepwn, PresetBinary.PRIMEPWN)
        bindPresetRow(binding.itemPresetA6Barking, binding.tvBadgeA6Barking, PresetBinary.A6BARKING)
        bindPresetRow(binding.itemPresetGaster, binding.tvBadgeGaster, PresetBinary.GASTER)
        bindPresetRow(binding.itemPresetCheckra1n, binding.tvBadgeCheckra1n, PresetBinary.CHECKRA1N)
        bindPresetRow(binding.itemPresetPalera1n, binding.tvBadgePalera1n, PresetBinary.PALERA1N)

        binding.itemPickLocalFile.setOnClickListener {
            dialog.dismiss()
            onPickLocalFile()
        }

        binding.btnSheetCancel.setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
    }
}
