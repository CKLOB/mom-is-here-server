package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class VoiceServiceImpl(
    private val openAiSpeechClient: OpenAiSpeechClient,
    private val voiceTranscriptRepository: VoiceTranscriptRepository,
) : VoiceService {
    // 공급자 호출을 트랜잭션 밖에서 끝내고 결과만 저장한다.
    override fun transcribe(reqDto: TranscribeVoiceReqDto): VoiceTranscriptResDto {
        val text = openAiSpeechClient.transcribe(reqDto.audio)
        return voiceTranscriptRepository.save(VoiceTranscript(userId = reqDto.userId, text = text)).toResDto()
    }

    override fun synthesize(reqDto: SynthesizeSpeechReqDto): ByteArray = openAiSpeechClient.synthesize(reqDto.text.trim())

    // ponytail: 최근 100건만 돌려준다. 그보다 많이 볼 일이 생기면 페이지 조회로 바꾼다.
    @Transactional(readOnly = true)
    override fun queryTranscripts(reqDto: QueryVoiceTranscriptsReqDto): List<VoiceTranscriptResDto> =
        voiceTranscriptRepository.findTop100ByUserIdOrderByIdDesc(reqDto.userId).map { it.toResDto() }

    @Transactional
    override fun deleteTranscript(reqDto: DeleteVoiceTranscriptReqDto) {
        val transcript =
            voiceTranscriptRepository.findByIdAndUserId(reqDto.transcriptId, reqDto.userId)
                ?: throw ExpectedException("음성 기록을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
        voiceTranscriptRepository.delete(transcript)
    }

    @Transactional
    override fun deleteAllTranscripts(reqDto: DeleteAllVoiceTranscriptsReqDto) {
        voiceTranscriptRepository.deleteAllByUserId(reqDto.userId)
    }
}
