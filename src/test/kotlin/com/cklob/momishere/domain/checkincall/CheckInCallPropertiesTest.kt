package com.cklob.momishere.domain.checkincall

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import kotlin.test.Test
import kotlin.test.assertEquals

class CheckInCallPropertiesTest {
    // 실제 application.yml의 자리표시자까지 함께 확인한다.
    private val runner =
        ApplicationContextRunner()
            .withInitializer(ConfigDataApplicationContextInitializer())
            .withUserConfiguration(TestConfig::class.java)

    @Test
    fun `테스트 발신 허용 목록이 비어 있어도 기동하고 아무도 허용하지 않는다`() {
        runner.withPropertyValues("CHECK_IN_CALL_TEST_MEMBER_IDS=").run {
            val properties = it.getBean(CheckInCallProperties::class.java)
            assertEquals(emptySet(), properties.testMemberIds)
            assertEquals(300L, properties.lateAcceptSeconds)
        }
    }

    @Test
    fun `테스트 발신 허용 목록은 쉼표로 여러 회원을 받는다`() {
        runner.withPropertyValues("CHECK_IN_CALL_TEST_MEMBER_IDS=1, 2").run {
            assertEquals(setOf(1L, 2L), it.getBean(CheckInCallProperties::class.java).testMemberIds)
        }
    }

    @EnableConfigurationProperties(CheckInCallProperties::class)
    private class TestConfig
}
