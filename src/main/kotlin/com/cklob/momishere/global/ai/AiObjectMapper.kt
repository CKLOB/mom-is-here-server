package com.cklob.momishere.global.ai

import com.cklob.momishere.global.ai.client.infrastructure.Serializer
import com.fasterxml.jackson.databind.AnnotationIntrospector
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.introspect.Annotated
import com.fasterxml.jackson.databind.introspect.AnnotatedMethod
import com.fasterxml.jackson.databind.introspect.NopAnnotationIntrospector

/**
 * AI 서비스와 주고받는 JSON은 모두 이 매퍼로 읽고 쓴다. 생성 [Serializer]를 직접 쓰면 정수 enum이 깨진다.
 *
 * 생성 코드는 정수 enum에도 `@JsonProperty("1")`만 붙인다. Jackson은 이것을 문자열 `"1"`로 쓰고, 숫자는 순서 번호(0부터)로 읽는다.
 */
val aiObjectMapper: ObjectMapper =
    Serializer.jacksonObjectMapper.copy().apply {
        setAnnotationIntrospector(
            AnnotationIntrospector.pair(IntEnumValueIntrospector, serializationConfig.annotationIntrospector),
        )
    }

/** 생성된 정수 enum의 `value: Int`를 `@JsonValue`로 다룬다. 문자열 enum은 건드리지 않는다. */
private object IntEnumValueIntrospector : NopAnnotationIntrospector() {
    private fun readResolve(): Any = IntEnumValueIntrospector

    override fun hasAsValue(a: Annotated): Boolean? =
        if (a is AnnotatedMethod && a.declaringClass.isEnum && a.name == "getValue" && a.rawType == Int::class.java) true else null
}
