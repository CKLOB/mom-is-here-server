package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.call.AiCallService
import com.cklob.momishere.domain.ai.voice.AiSpeechClient
import com.cklob.momishere.domain.ai.voiceclone.SynthesizedSpeechResDto
import com.cklob.momishere.domain.ai.voiceclone.VoiceSource
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import io.swagger.v3.oas.annotations.media.Schema
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

data class AlarmVoiceReqDto(
    @Schema(description = "등록한 음색을 쓸 회원 ID입니다. 없거나 그 음색을 쓸 수 없으면 personaId에 고른 목소리나 기본 음성입니다.")
    val voiceOwnerId: Long? = null,
    @Schema(description = "사용자 지정 AI 페르소나 ID입니다. 본인 페르소나가 아니면 404입니다.")
    val personaId: Long? = null,
)

/**
 * 깨우는 말. 등록한 음색으로 아무 글이나 읽지 못하게 여기 적은 문장만 읽는다.
 * 누구의 목소리로 읽을지, 무슨 알람인지 모르므로 엄마나 아빠라는 말, 시각, 하지 않은 약속을 넣지 않는다.
 */
private val WAKE_UP_TEXTS =
    mapOf(
        MemberLanguage.KO to
            listOf(
                "일어나자. 맞춰 둔 시간이 됐어. 눈 뜨고, 기지개 한번 쭉 켜고, 천천히 일어나 보자.",
                "이제 일어날 시간이야. 그대로 있으면 또 잠든다. 이불부터 걷고, 일어나서 물 한 잔 마시자.",
                "알람 울린다, 이제 일어나야지. 더 눕고 싶어도 지금 일어나자. 옳지, 천천히 몸부터 일으켜 봐.",
            ),
        MemberLanguage.EN to
            listOf(
                "Time to get up, sweetheart. Your alarm is going off. Open your eyes, have a good stretch, and take it slow.",
                "Come on, it's time to wake up. If you stay there, you'll fall back asleep. Get up and have a glass of water.",
                "Your alarm is ringing, honey. Even if you'd rather stay in bed, let's get up now. Sit up first, nice and slow.",
            ),
        MemberLanguage.JA to
            listOf(
                "起きる時間だよ。アラームが鳴ってるよ。目を開けて、ぐーっと伸びをして、ゆっくり起きようね。",
                "ほら、そろそろ起きようか。そのままだと、また寝ちゃうよ。お布団から出て、お水を一杯飲もうね。",
                "アラームが鳴ってるよ。まだ横になっていたくても、今起きようね。まずは、ゆっくり体を起こしてごらん。",
            ),
    )

/** 같은 알람을 다시 받아도 같은 문장이다. */
fun wakeUpText(
    language: MemberLanguage,
    actionId: Long,
): String = WAKE_UP_TEXTS.getValue(language).let { it[Math.floorMod(actionId, it.size)] }

/** 맞춘 알람에 쓸 깨우는 말을 합성한다 (#301). 음성은 저장하지 않는다. AI 서비스를 기다리는 동안 DB 트랜잭션을 잡지 않는다. */
@Service
class AlarmVoiceService(
    private val aiActionService: AiActionService,
    private val aiCallService: AiCallService,
    private val aiSpeechClient: AiSpeechClient,
    private val memberService: MemberService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun synthesize(
        memberId: Long,
        actionId: Long,
        reqDto: AlarmVoiceReqDto,
    ): SynthesizedSpeechResDto {
        aiActionService.requireAlarm(memberId, actionId)
        val voice = aiCallService.findVoice(memberId, reqDto.voiceOwnerId, reqDto.personaId)
        val source = voice?.source ?: VoiceSource.DEFAULT
        // 사칭 의심 시 추적용 감사 로그.
        log.info("Alarm voice requesterId={} ownerId={} source={} actionId={}", memberId, reqDto.voiceOwnerId, source, actionId)
        val language = memberService.findLanguage(memberId)
        return SynthesizedSpeechResDto(
            aiSpeechClient.synthesize(memberId, wakeUpText(language, actionId), voice?.voiceId, language),
            source,
        )
    }
}
