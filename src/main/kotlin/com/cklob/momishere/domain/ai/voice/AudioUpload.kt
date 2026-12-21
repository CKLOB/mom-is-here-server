package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus

// 짧은 음성 질문용 한도다. OpenAI 전사 API 한도(25MB)보다 작게 잡는다. application.yml의 multipart 한도와 맞춘다.
const val MAX_AUDIO_BYTES = 10L * 1024 * 1024

// OpenAI 전사 API가 받는 형식(flac, mp3, mp4, mpeg, mpga, m4a, ogg, wav, webm)의 MIME 타입이다.
private val ALLOWED_AUDIO_TYPES =
    setOf(
        "audio/flac",
        "audio/x-flac",
        "audio/mpeg",
        "audio/mp3",
        "audio/mp4",
        "audio/m4a",
        "audio/x-m4a",
        "audio/ogg",
        "audio/wav",
        "audio/x-wav",
        "audio/wave",
        "audio/webm",
    )

/** 업로드된 음성 파일의 크기와 형식을 공급자에 보내기 전에 확인한다. */
fun validateAudioUpload(
    size: Long,
    contentType: String?,
) {
    if (size <= 0) throw ExpectedException("음성 파일이 비어 있습니다.", HttpStatus.BAD_REQUEST)
    if (size > MAX_AUDIO_BYTES) {
        throw ExpectedException("음성 파일은 ${MAX_AUDIO_BYTES / 1024 / 1024}MB 이하여야 합니다.", HttpStatus.PAYLOAD_TOO_LARGE)
    }
    val mimeType = contentType?.substringBefore(';')?.trim()?.lowercase()
    if (mimeType !in ALLOWED_AUDIO_TYPES) {
        throw ExpectedException("지원하지 않는 음성 형식입니다. mp3, m4a, wav, webm, ogg, flac 파일을 올려 주세요.", HttpStatus.UNSUPPORTED_MEDIA_TYPE)
    }
}

class AudioFile(
    val bytes: ByteArray,
    val filename: String,
    val contentType: String,
)
