package net.astreel.andra1n.ui

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import net.astreel.andra1n.R
import net.astreel.andra1n.core.ReleaseInfo
import net.astreel.andra1n.databinding.DialogUpdateBinding

/**
 * Диалог уведомления о доступной новой версии andra1n на GitHub Releases.
 */
object UpdateDialog {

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
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }

        binding.tvUpdateTitle.text = context.getString(R.string.update_title, release.version)
        binding.tvUpdateVersions.text = context.getString(R.string.update_versions, currentVersion, release.version)
        binding.tvUpdateChangelog.text = release.changelog
            ?: context.getString(R.string.update_changelog_fallback)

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

    private fun openUrl(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(context, url, Toast.LENGTH_LONG).show()
        }
    }
}
