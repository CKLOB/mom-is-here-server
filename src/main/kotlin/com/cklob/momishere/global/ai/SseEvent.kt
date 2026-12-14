package com.cklob.momishere.global.ai

/** SSE 이벤트 하나. `event:` 줄이 없으면 [name]은 `message`다. */
data class SseEvent(
    val name: String,
    val data: String,
)

/**
 * `text/event-stream` 본문을 이벤트 목록으로 나눈다. 빈 줄이 이벤트 경계이고, `:`로 시작하는 줄(주석)은 버린다.
 * `data:` 줄이 여러 개면 줄바꿈으로 잇는다. data가 없는 이벤트는 버린다.
 */
fun parseSse(text: String): List<SseEvent> =
    text
        .replace("\r\n", "\n")
        .split("\n\n")
        .mapNotNull { block ->
            var name = "message"
            val data = mutableListOf<String>()
            for (line in block.lines()) {
                when {
                    line.startsWith(":") -> Unit
                    line.startsWith("event:") -> name = line.removePrefix("event:").trim()
                    line.startsWith("data:") -> data += line.removePrefix("data:").removePrefix(" ")
                }
            }
            if (data.isEmpty()) null else SseEvent(name, data.joinToString("\n"))
        }
