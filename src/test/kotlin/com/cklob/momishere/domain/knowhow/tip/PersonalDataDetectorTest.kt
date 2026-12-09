package com.cklob.momishere.domain.knowhow.tip

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PersonalDataDetectorTest {
    @Test
    fun `휴대폰 번호는 구분자가 있든 없든 찾는다`() {
        listOf(
            "연락 주세요 010-1234-5678",
            "01012345678로 문자",
            "010 1234 5678",
            "010.123.4567",
            "+82 10-1234-5678",
        ).forEach { assertTrue(containsPersonalData(it), it) }
    }

    @Test
    fun `지역 번호 전화번호를 찾는다`() {
        assertTrue(containsPersonalData("가게 번호 02-123-4567"))
        assertTrue(containsPersonalData("031-1234-5678로 전화"))
    }

    @Test
    fun `이메일 주소를 찾는다`() {
        assertTrue(containsPersonalData("문의는 mom.here+tip@example.co.kr 로"))
    }

    @Test
    fun `생활 팁에 흔한 숫자와 단위는 개인정보로 보지 않는다`() {
        listOf(
            "물 500ml에 식초 2큰술을 넣고 10-15분 담가 두세요.",
            "2026-12-08에 확인했습니다.",
            "섭씨 30도, 1200rpm으로 탈수",
            "트위터 @mom_here 참고",
        ).forEach { assertFalse(containsPersonalData(it), it) }
    }
}
