package org.fossify.messages.translation

import android.widget.Toast
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.R
import org.fossify.messages.activities.SimpleActivity
import org.fossify.messages.dialogs.SelectTextDialog
import org.fossify.messages.dialogs.TranslationSettingsDialog
import org.fossify.messages.extensions.config
import java.io.IOException
import java.util.Locale

/**
 * The "Translate" action of a message: asks for the server once, asks for consent once,
 * then shows the translation. Only the template made by [MessageMasker] leaves the device.
 */
class TranslateAction(private val activity: SimpleActivity) {
    fun run(text: String) {
        val config = activity.config
        when {
            config.translationServerUrl.isEmpty() || config.translationServerToken.isEmpty() -> {
                TranslationSettingsDialog(activity) { run(text) }
            }

            !config.translationConsentGiven -> {
                ConfirmationDialog(
                    activity = activity,
                    message = activity.getString(R.string.translation_consent),
                    positive = R.string.translate_message,
                    negative = org.fossify.commons.R.string.cancel
                ) {
                    config.translationConsentGiven = true
                    run(text)
                }
            }

            else -> translate(text)
        }
    }

    private fun translate(text: String) {
        val config = activity.config
        // The language subtag alone ("ru", not "ru-RU"): one stored translation serves every region.
        val target = config.translationTargetLanguage.ifEmpty {
            Locale.getDefault().toLanguageTag().substringBefore('-')
        }
        activity.toast(R.string.translating)
        ensureBackgroundThread {
            try {
                val masked = MessageMasker.mask(text)
                val translated = TranslationClient.translate(
                    serverUrl = config.translationServerUrl,
                    token = config.translationServerToken,
                    template = masked.template,
                    target = target
                )
                val result = MessageMasker.unmask(translated, masked.values)
                activity.runOnUiThread {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        SelectTextDialog(activity, result)
                    }
                }
            } catch (e: IOException) {
                val reason = e.message ?: e.javaClass.simpleName
                activity.runOnUiThread {
                    activity.toast(activity.getString(R.string.translation_failed, reason), Toast.LENGTH_LONG)
                }
            }
        }
    }
}
