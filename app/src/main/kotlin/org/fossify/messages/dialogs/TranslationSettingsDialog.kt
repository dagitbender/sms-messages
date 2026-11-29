package org.fossify.messages.dialogs

import android.content.DialogInterface.BUTTON_POSITIVE
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.toast
import org.fossify.messages.R
import org.fossify.messages.activities.SimpleActivity
import org.fossify.messages.databinding.DialogTranslationSettingsBinding
import org.fossify.messages.extensions.config

/** Where translations come from: the server address and the token it expects. */
class TranslationSettingsDialog(
    private val activity: SimpleActivity,
    private val onSaved: () -> Unit = {},
) {
    private val languageTag = Regex("[a-z]{2,3}(-[a-z0-9]{2,8})?")

    init {
        val config = activity.config
        val binding = DialogTranslationSettingsBinding.inflate(activity.layoutInflater).apply {
            translationServerUrl.setText(config.translationServerUrl)
            translationServerToken.setText(config.translationServerToken)
            translationTargetLanguage.setText(config.translationTargetLanguage)
        }

        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(binding.root, this, R.string.translation_settings) { alertDialog ->
                    alertDialog.getButton(BUTTON_POSITIVE).setOnClickListener {
                        val url = binding.translationServerUrl.text.toString().trim()
                        val token = binding.translationServerToken.text.toString().trim()
                        val language = binding.translationTargetLanguage.text.toString().trim().lowercase()
                        // Both empty switches translation off; otherwise both are needed.
                        val bothEmpty = url.isEmpty() && token.isEmpty()
                        if (!bothEmpty && (!url.startsWith("https://") || token.isEmpty())) {
                            activity.toast(R.string.translation_settings_invalid)
                            return@setOnClickListener
                        }

                        if (language.isNotEmpty() && !languageTag.matches(language)) {
                            activity.toast(R.string.translation_language_invalid)
                            return@setOnClickListener
                        }

                        config.translationServerUrl = url
                        config.translationServerToken = token
                        config.translationTargetLanguage = language
                        alertDialog.dismiss()
                        if (!bothEmpty) {
                            onSaved()
                        }
                    }
                }
            }
    }
}
