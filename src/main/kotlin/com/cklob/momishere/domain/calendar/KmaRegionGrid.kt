package com.cklob.momishere.domain.calendar

/** 기상청 단기예보 격자 좌표(nx, ny)와 캐시 키 정규화에 쓰는 대표 시도코드. */
data class KmaGrid(
    val canonicalCode: String,
    val nx: Int,
    val ny: Int,
)

/**
 * 한국 17개 광역 시·도의 지역 코드(regionCode)를 기상청 단기예보 대표 격자(nx, ny)로 매핑한다 (ADR 0020).
 *
 * 지원하는 입력 형식:
 * - 행정표준코드 시도코드 2자리 (`11`, `26`, ..., `50`, 강원 `42`/`51`, 전북 `45`/`52`)
 * - 5~10자리 법정동·행정동 코드 (`11680`, `1168010100` 등 앞 2자리 시도코드 추출)
 * - ISO 3166-2:KR 형태 (`KR-11`, `KR_11`)
 * - 영문·한글 시도명 (`SEOUL`, `서울`, `서울특별시` 등)
 */
object KmaRegionGrid {
    private val seoul = KmaGrid("11", nx = 60, ny = 127)
    private val busan = KmaGrid("26", nx = 98, ny = 76)
    private val daegu = KmaGrid("27", nx = 89, ny = 90)
    private val incheon = KmaGrid("28", nx = 55, ny = 124)
    private val gwangju = KmaGrid("29", nx = 58, ny = 74)
    private val daejeon = KmaGrid("30", nx = 67, ny = 100)
    private val ulsan = KmaGrid("31", nx = 102, ny = 84)
    private val sejong = KmaGrid("36", nx = 66, ny = 103)
    private val gyeonggi = KmaGrid("41", nx = 60, ny = 120)
    private val gangwon = KmaGrid("51", nx = 73, ny = 134)
    private val chungbuk = KmaGrid("43", nx = 69, ny = 107)
    private val chungnam = KmaGrid("44", nx = 68, ny = 100)
    private val jeonbuk = KmaGrid("52", nx = 63, ny = 89)
    private val jeonnam = KmaGrid("46", nx = 51, ny = 67)
    private val gyeongbuk = KmaGrid("47", nx = 87, ny = 106)
    private val gyeongnam = KmaGrid("48", nx = 91, ny = 77)
    private val jeju = KmaGrid("50", nx = 52, ny = 38)

    private val bySidoCode: Map<String, KmaGrid> =
        mapOf(
            "11" to seoul,
            "26" to busan,
            "27" to daegu,
            "28" to incheon,
            "29" to gwangju,
            "30" to daejeon,
            "31" to ulsan,
            "36" to sejong,
            "41" to gyeonggi,
            // 강원특별자치도: 구 코드(42)와 신 코드(51) 모두 같은 격자·캐시 키(51)로 정규화한다.
            "42" to gangwon,
            "51" to gangwon,
            "43" to chungbuk,
            "44" to chungnam,
            // 전북특별자치도: 구 코드(45)와 신 코드(52) 모두 같은 격자·캐시 키(52)로 정규화한다.
            "45" to jeonbuk,
            "52" to jeonbuk,
            "46" to jeonnam,
            "47" to gyeongbuk,
            "48" to gyeongnam,
            "50" to jeju,
        )

    private val byAlias: Map<String, KmaGrid> =
        mapOf(
            "SEOUL" to seoul,
            "서울" to seoul,
            "서울시" to seoul,
            "서울특별시" to seoul,
            "BUSAN" to busan,
            "부산" to busan,
            "부산시" to busan,
            "부산광역시" to busan,
            "DAEGU" to daegu,
            "대구" to daegu,
            "대구시" to daegu,
            "대구광역시" to daegu,
            "INCHEON" to incheon,
            "인천" to incheon,
            "인천시" to incheon,
            "인천광역시" to incheon,
            "GWANGJU" to gwangju,
            "광주" to gwangju,
            "광주시" to gwangju,
            "광주광역시" to gwangju,
            "DAEJEON" to daejeon,
            "대전" to daejeon,
            "대전시" to daejeon,
            "대전광역시" to daejeon,
            "ULSAN" to ulsan,
            "울산" to ulsan,
            "울산시" to ulsan,
            "울산광역시" to ulsan,
            "SEJONG" to sejong,
            "세종" to sejong,
            "세종시" to sejong,
            "세종특별자치시" to sejong,
            "GYEONGGI" to gyeonggi,
            "경기" to gyeonggi,
            "경기도" to gyeonggi,
            "GANGWON" to gangwon,
            "강원" to gangwon,
            "강원도" to gangwon,
            "강원특별자치도" to gangwon,
            "CHUNGBUK" to chungbuk,
            "충북" to chungbuk,
            "충청북도" to chungbuk,
            "CHUNGNAM" to chungnam,
            "충남" to chungnam,
            "충청남도" to chungnam,
            "JEONBUK" to jeonbuk,
            "전북" to jeonbuk,
            "전라북도" to jeonbuk,
            "전북특별자치도" to jeonbuk,
            "JEONNAM" to jeonnam,
            "전남" to jeonnam,
            "전라남도" to jeonnam,
            "GYEONGBUK" to gyeongbuk,
            "경북" to gyeongbuk,
            "경상북도" to gyeongbuk,
            "GYEONGNAM" to gyeongnam,
            "경남" to gyeongnam,
            "경상남도" to gyeongnam,
            "JEJU" to jeju,
            "제주" to jeju,
            "제주도" to jeju,
            "제주특별자치도" to jeju,
        )

    fun resolve(regionCode: String): KmaGrid? {
        val trimmed = regionCode.trim()
        if (trimmed.isEmpty()) return null

        val upper = trimmed.uppercase()
        val normalized =
            if (upper.startsWith("KR-") || upper.startsWith("KR_")) {
                upper.substring(3)
            } else {
                upper
            }

        bySidoCode[normalized]?.let { return it }
        if (normalized.length in 5..10 && normalized.all(Char::isDigit)) {
            bySidoCode[normalized.substring(0, 2)]?.let { return it }
        }
        return byAlias[normalized]
    }
}
