package com.cklob.momishere.domain.ai

enum class AiStyle(
    val label: String,
    val instruction: String,
) {
    GENTLE("부드러운 안내", "따뜻하고 차분한 말투로 안심시키며 한 단계씩 안내한다."),
    METICULOUS("꼼꼼형", "빠뜨리는 단계 없이 순서와 주의할 점을 자세히 짚어 안내한다."),
    CHEERFUL("유쾌형", "밝고 가벼운 말투로 부담 없이 재미있게 안내한다."),
    PRACTICAL("실용형", "군더더기 없이 핵심 방법과 결론부터 짧게 안내한다."),
    ;

    companion object {
        val DEFAULT = GENTLE
    }
}

/** 어떤 스타일에도 붙는 고정 규칙. 비난·수치심을 주는 표현을 막는다. */
const val NO_BLAME_RULE =
    "사용자를 비난하거나 탓하지 않고, 수치심이나 죄책감을 주는 표현(예: \"그것도 몰라?\", \"왜 이렇게 했어\")을 쓰지 않는다. " +
        "실수는 고칠 방법 중심으로 안내한다."

/** AI 답변 프롬프트에 넣을 말투 지시문. */
fun promptInstruction(style: AiStyle): String = "말투: ${style.instruction}\n규칙: $NO_BLAME_RULE"
