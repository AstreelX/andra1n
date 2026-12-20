package net.astreel.andra1n.ui

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import net.astreel.andra1n.R
import net.astreel.andra1n.core.ChangelogMarkdown
import net.astreel.andra1n.core.ReleaseInfo
import net.astreel.andra1n.databinding.DialogUpdateBinding

/**
 * Диалог уведомления о доступной новой версии andra1n на GitHub Releases.
 */
object UpdateDialog {

    private const val MAX_DIALOG_WIDTH_DP = 420

    fun show(
        context: Context,
        currentVersion: String,
        release: ReleaseInfo,
        onSkipVersion: (String) -> Unit
    ) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val binding = DialogUpdateBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = context.resources.displayMetrics
            val maxWidthPx = (MAX_DIALOG_WIDTH_DP * dm.density).toInt()
            val targetWidth = minOf(dm.widthPixels, maxWidthPx)
            setLayout(targetWidth, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }

        binding.tvUpdateTitle.text = context.getString(R.string.update_title, release.version)
        binding.tvUpdateVersions.text = context.getString(R.string.update_versions, currentVersion, release.version)

        val rawChangelog = release.changelog
            ?: context.getString(R.string.update_changelog_fallback)
        binding.tvUpdateChangelog.text = renderChangelog(context, rawChangelog)

        val directApkUrl = release.apkDownloadUrl
        if (directApkUrl != null) {
            binding.btnUpdatePrimary.text = context.getString(R.string.update_btn_download_apk)
            binding.btnUpdateReleasePage.visibility = View.VISIBLE
            binding.btnUpdatePrimary.setOnClickListener {
                dialog.dismiss()
                openUrl(context, directApkUrl)
            }
            binding.btnUpdateReleasePage.setOnClickListener {
                dialog.dismiss()
                openUrl(context, release.htmlUrl)
            }
        } else {
            binding.btnUpdatePrimary.text = context.getString(R.string.update_btn_download)
            binding.btnUpdateReleasePage.visibility = View.GONE
            binding.btnUpdatePrimary.setOnClickListener {
                dialog.dismiss()
                openUrl(context, release.htmlUrl)
            }
        }

        binding.btnUpdateSkip.setOnClickListener {
            onSkipVersion(release.version)
            dialog.dismiss()
        }

        binding.btnUpdateLater.setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun renderChangelog(context: Context, raw: String): CharSequence {
        val codeColor = ContextCompat.getColor(context, R.color.accent_blue)
        val headingColor = ContextCompat.getColor(context, R.color.accent_green)
        val sb = SpannableStringBuilder()

        for (segment in ChangelogMarkdown.parse(raw)) {
            val start = sb.length
            sb.append(segment.text)
            val end = sb.length
            when (segment.style) {
                ChangelogMarkdown.Style.BOLD -> {
                    sb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                ChangelogMarkdown.Style.CODE -> {
                    sb.setSpan(ForegroundColorSpan(codeColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                ChangelogMarkdown.Style.HEADING -> {
                    sb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(headingColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                ChangelogMarkdown.Style.PLAIN -> Unit
            }
        }
        return sb
    }

    private fun openUrl(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(context, url, Toast.LENGTH_LONG).show()
        }
    }
}
