package com.focusclass.app.core.hardware

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Bundle
import androidx.core.content.IntentCompat
import com.focusclass.app.core.utils.FocusPayload
import com.focusclass.app.core.utils.PayloadParser
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

enum class NfcStatus {
    NOT_SUPPORTED,
    DISABLED,
    READY
}

sealed interface NfcWriteResult {
    data object Success : NfcWriteResult
    data object TagReadOnly : NfcWriteResult
    data class InsufficientCapacity(val requiredBytes: Int, val availableBytes: Int) : NfcWriteResult
    data class Error(val message: String) : NfcWriteResult
}

@Singleton
class NfcManager @Inject constructor() {

    companion object {
        private const val READER_FLAGS =
            NfcAdapter.FLAG_READER_NFC_A or
                NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or
                NfcAdapter.FLAG_READER_NFC_V

        private const val PRESENCE_CHECK_DELAY_MS = 350
    }

    fun getNfcStatus(context: Context): NfcStatus {
        val adapter = NfcAdapter.getDefaultAdapter(context) ?: return NfcStatus.NOT_SUPPORTED
        return if (adapter.isEnabled) NfcStatus.READY else NfcStatus.DISABLED
    }

    fun extractPayloadFromIntent(intent: Intent?): FocusPayload? {
        if (intent == null) return null
        val action = intent.action
        if (action != NfcAdapter.ACTION_NDEF_DISCOVERED &&
            action != NfcAdapter.ACTION_TECH_DISCOVERED &&
            action != NfcAdapter.ACTION_TAG_DISCOVERED
        ) {
            return null
        }

        val rawMessages = IntentCompat.getParcelableArrayExtra(
            intent,
            NfcAdapter.EXTRA_NDEF_MESSAGES,
            NdefMessage::class.java
        )
        rawMessages?.forEach { parcelable ->
            val msg = parcelable as? NdefMessage ?: return@forEach
            val payload = parseNdefMessage(msg)
            if (payload != null) return payload
        }

        return PayloadParser.parse(intent.dataString)
    }

    fun enableReadMode(
        activity: Activity,
        onPayloadDetected: (FocusPayload) -> Unit,
        onError: (String) -> Unit = {}
    ): Boolean {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return false
        if (!adapter.isEnabled) return false

        val extras = Bundle().apply {
            putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, PRESENCE_CHECK_DELAY_MS)
        }

        adapter.enableReaderMode(
            activity,
            { tag ->
                val result = readPayloadFromTag(tag)
                activity.runOnUiThread {
                    result.fold(
                        onSuccess = { payload ->
                            if (payload != null) {
                                onPayloadDetected(payload)
                            } else {
                                onError("هذا الكارت غير مبرمج لتطبيق FocusClass")
                            }
                        },
                        onFailure = { error ->
                            onError(error.message ?: "تعذرت قراءة الكارت، قرّب الكارت بثبات")
                        }
                    )
                }
            },
            READER_FLAGS,
            extras
        )
        return true
    }

    fun enableWriteTeacherCardMode(
        activity: Activity,
        rawCardToken: String,
        onWriteResult: (NfcWriteResult) -> Unit
    ): Boolean {
        val ndefMessage = buildTeacherCardMessage(
            packageName = activity.packageName,
            rawCardToken = rawCardToken
        )
        return enableWriteMessageMode(activity, ndefMessage, onWriteResult)
    }

    fun enableWriteStudentCardMode(
        activity: Activity,
        rawStudentToken: String,
        onWriteResult: (NfcWriteResult) -> Unit
    ): Boolean {
        val uriRecord = NdefRecord.createUri(PayloadParser.buildStudentUri(rawStudentToken))
        val ndefMessage = NdefMessage(arrayOf(uriRecord))
        return enableWriteMessageMode(activity, ndefMessage, onWriteResult)
    }

    private fun enableWriteMessageMode(
        activity: Activity,
        ndefMessage: NdefMessage,
        onWriteResult: (NfcWriteResult) -> Unit
    ): Boolean {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return false
        if (!adapter.isEnabled) return false

        val extras = Bundle().apply {
            putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, PRESENCE_CHECK_DELAY_MS)
        }

        adapter.enableReaderMode(
            activity,
            { tag ->
                val writeResult = writeNdefMessageToTag(tag, ndefMessage)
                activity.runOnUiThread { onWriteResult(writeResult) }
            },
            READER_FLAGS,
            extras
        )
        return true
    }

    fun disableReaderMode(activity: Activity) {
        runCatching {
            NfcAdapter.getDefaultAdapter(activity)?.disableReaderMode(activity)
        }
    }

    private fun buildTeacherCardMessage(packageName: String, rawCardToken: String): NdefMessage {
        val uriRecord = NdefRecord.createUri(PayloadParser.buildCardUri(rawCardToken))
        val aarRecord = NdefRecord.createApplicationRecord(packageName)
        return NdefMessage(arrayOf(uriRecord, aarRecord))
    }

    private fun readPayloadFromTag(tag: Tag): Result<FocusPayload?> {
        val ndef = Ndef.get(tag)
            ?: return Result.failure(IllegalStateException("الشريحة لا تدعم معيار NDEF (استخدم NTAG213 أو NTAG215)"))

        return try {
            val cached = ndef.cachedNdefMessage
            if (cached != null) {
                return Result.success(parseNdefMessage(cached))
            }
            ndef.connect()
            val message = ndef.ndefMessage
            Result.success(message?.let(::parseNdefMessage))
        } catch (e: IOException) {
            Result.failure(IOException("انقطع التلامس أثناء القراءة، أعد تمرير الكارت", e))
        } catch (e: FormatException) {
            Result.failure(FormatException("تنسيق بيانات الكارت تالف"))
        } finally {
            runCatching { ndef.close() }
        }
    }

    private fun writeNdefMessageToTag(tag: Tag, message: NdefMessage): NfcWriteResult {
        val requiredSize = message.toByteArray().size

        val ndef = Ndef.get(tag)
        if (ndef != null) {
            return try {
                ndef.connect()
                if (!ndef.isWritable) {
                    return NfcWriteResult.TagReadOnly
                }
                if (ndef.maxSize < requiredSize) {
                    return NfcWriteResult.InsufficientCapacity(
                        requiredBytes = requiredSize,
                        availableBytes = ndef.maxSize
                    )
                }
                ndef.writeNdefMessage(message)
                NfcWriteResult.Success
            } catch (e: IOException) {
                NfcWriteResult.Error("انقطع الاتصال قبل اكتمال الكتابة، ثبّت الكارت ثانية واحدة")
            } catch (e: FormatException) {
                NfcWriteResult.Error("فشل تنسيق بيانات الكارت")
            } finally {
                runCatching { ndef.close() }
            }
        }

        val formatable = NdefFormatable.get(tag)
            ?: return NfcWriteResult.Error("هذا النوع من الكروت غير مدعوم، استخدم كارت NTAG213 أو NTAG215")

        return try {
            formatable.connect()
            formatable.format(message)
            NfcWriteResult.Success
        } catch (e: IOException) {
            NfcWriteResult.Error("انقطع الاتصال أثناء تهيئة الكارت الجديد، حاول مجدداً")
        } catch (e: FormatException) {
            NfcWriteResult.Error("تعذر تهيئة الكارت بصيغة NDEF")
        } finally {
            runCatching { formatable.close() }
        }
    }

    private fun parseNdefMessage(message: NdefMessage): FocusPayload? {
        for (record in message.records) {
            val uriString = record.toUri()?.toString()
            if (!uriString.isNullOrBlank()) {
                val parsed = PayloadParser.parse(uriString)
                if (parsed != null) return parsed
            }

            if (record.tnf == NdefRecord.TNF_WELL_KNOWN && record.type.contentEquals(NdefRecord.RTD_TEXT)) {
                val text = decodeTextRecord(record)
                val parsed = PayloadParser.parse(text)
                if (parsed != null) return parsed
            }
        }
        return null
    }

    private fun decodeTextRecord(record: NdefRecord): String? {
        val payload = record.payload
        if (payload.isEmpty()) return null
        val isUtf16 = (payload[0].toInt() and 0x80) != 0
        val languageCodeLength = payload[0].toInt() and 0x3F
        if (payload.size <= languageCodeLength + 1) return null
        val charset = if (isUtf16) Charsets.UTF_16 else Charsets.UTF_8
        return String(payload, languageCodeLength + 1, payload.size - languageCodeLength - 1, charset)
    }
}