package com.cklob.momishere.domain.calendar

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/** 기상청 단기예보 격자 좌표(nx, ny)와 캐시 키 정규화에 쓰는 코드. */
data class KmaGrid(
    val canonicalCode: String,
    val nx: Int,
    val ny: Int,
)

/** 앱 지역 선택지 목록에 내려주는 지원 지역 항목. */
data class KmaRegion(
    val code: String,
    val sido: String,
    val name: String,
    val grid: KmaGrid,
)

/**
 * 위·경도(WGS84)를 기상청 단기예보 Lambert Conformal Conic(LCC) 격자 좌표(nx, ny)로 변환한다.
 * 기상청 단기예보 조회서비스 공식 변환 상수를 그대로 사용한다.
 */
internal fun kmaLatLonToGrid(
    lat: Double,
    lon: Double,
): Pair<Int, Int> {
    val degRad = PI / 180.0
    val re = 6371.00877 / 5.0
    val slat1 = 30.0 * degRad
    val slat2 = 60.0 * degRad
    val olon = 126.0 * degRad
    val olat = 38.0 * degRad
    val xo = 43.0
    val yo = 136.0

    val sn =
        ln(cos(slat1) / cos(slat2)) /
            ln(tan(PI * 0.25 + slat2 * 0.5) / tan(PI * 0.25 + slat1 * 0.5))
    val sf = tan(PI * 0.25 + slat1 * 0.5).pow(sn) * cos(slat1) / sn
    val ro = re * sf / tan(PI * 0.25 + olat * 0.5).pow(sn)

    val ra = re * sf / tan(PI * 0.25 + lat * degRad * 0.5).pow(sn)
    var theta = lon * degRad - olon
    if (theta > PI) theta -= 2.0 * PI
    if (theta < -PI) theta += 2.0 * PI
    theta *= sn

    val nx = floor(ra * sin(theta) + xo + 0.5).toInt()
    val ny = floor(ro - ra * cos(theta) + yo + 0.5).toInt()
    return nx to ny
}

/**
 * 한국 17개 광역 시·도와 주요 시·군·구(서울 25구, 경기 31시·군, 6대 광역시 구·군)의
 * 지역 코드(regionCode)를 기상청 단기예보 격자(nx, ny)로 매핑한다 (ADR 0020).
 *
 * 지원하는 입력 형식:
 * - 시·도 + 구·군 (`서울 마포구`, `서울특별시 마포구`, `경기 성남시`, `부산 해운대구` 등)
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

    private fun subregion(
        sidoCode: String,
        sidoName: String,
        name: String,
        lat: Double,
        lon: Double,
    ): KmaRegion {
        val (nx, ny) = kmaLatLonToGrid(lat, lon)
        return KmaRegion(
            code = "$sidoName $name",
            sido = sidoName,
            name = name,
            grid = KmaGrid(canonicalCode = "$sidoCode:$nx:$ny", nx = nx, ny = ny),
        )
    }

    private fun sidoRegion(
        sidoName: String,
        grid: KmaGrid,
    ): KmaRegion =
        KmaRegion(
            code = sidoName,
            sido = sidoName,
            name = ALL_SUBREGION_LABEL,
            grid = grid,
        )

    // 각 구·군청(시청) 위·경도를 LCC 공식으로 변환해 격자를 계산한다.
    private val subregions: List<KmaRegion> =
        listOf(
            // 서울특별시 (25개 구)
            subregion("11", "서울", "종로구", 37.573050, 126.979189),
            subregion("11", "서울", "중구", 37.564091, 126.997940),
            subregion("11", "서울", "용산구", 37.532600, 126.990042),
            subregion("11", "서울", "성동구", 37.563341, 127.036965),
            subregion("11", "서울", "광진구", 37.538484, 127.082294),
            subregion("11", "서울", "동대문구", 37.574368, 127.039551),
            subregion("11", "서울", "중랑구", 37.606560, 127.092652),
            subregion("11", "서울", "성북구", 37.589116, 127.018215),
            subregion("11", "서울", "강북구", 37.639610, 127.025657),
            subregion("11", "서울", "도봉구", 37.668773, 127.047071),
            subregion("11", "서울", "노원구", 37.654192, 127.056793),
            subregion("11", "서울", "은평구", 37.602696, 126.929116),
            subregion("11", "서울", "서대문구", 37.579116, 126.936779),
            subregion("11", "서울", "마포구", 37.566324, 126.901491),
            subregion("11", "서울", "양천구", 37.516872, 126.866399),
            subregion("11", "서울", "강서구", 37.550979, 126.849538),
            subregion("11", "서울", "구로구", 37.495486, 126.887369),
            subregion("11", "서울", "금천구", 37.456872, 126.895528),
            subregion("11", "서울", "영등포구", 37.526372, 126.896228),
            subregion("11", "서울", "동작구", 37.512402, 126.939252),
            subregion("11", "서울", "관악구", 37.478406, 126.951613),
            subregion("11", "서울", "서초구", 37.483712, 127.032411),
            subregion("11", "서울", "강남구", 37.517236, 127.047325),
            subregion("11", "서울", "송파구", 37.514544, 127.106597),
            subregion("11", "서울", "강동구", 37.530125, 127.123762),
            // 경기도 (31개 시·군)
            subregion("41", "경기", "수원시", 37.263573, 127.028601),
            subregion("41", "경기", "용인시", 37.241086, 127.177554),
            subregion("41", "경기", "고양시", 37.658360, 126.832020),
            subregion("41", "경기", "화성시", 37.199493, 126.831189),
            subregion("41", "경기", "성남시", 37.420027, 127.126777),
            subregion("41", "경기", "부천시", 37.503414, 126.766031),
            subregion("41", "경기", "남양주시", 37.636003, 127.216528),
            subregion("41", "경기", "안산시", 37.321878, 126.830885),
            subregion("41", "경기", "평택시", 36.992108, 127.112945),
            subregion("41", "경기", "안양시", 37.394253, 126.956821),
            subregion("41", "경기", "시흥시", 37.380018, 126.802978),
            subregion("41", "경기", "파주시", 37.759869, 126.780178),
            subregion("41", "경기", "김포시", 37.615246, 126.715632),
            subregion("41", "경기", "의정부시", 37.738098, 127.033682),
            subregion("41", "경기", "광주시", 37.429237, 127.255047),
            subregion("41", "경기", "하남시", 37.539265, 127.214891),
            subregion("41", "경기", "광명시", 37.478568, 126.864648),
            subregion("41", "경기", "군포시", 37.361665, 126.935181),
            subregion("41", "경기", "양주시", 37.785288, 127.045845),
            subregion("41", "경기", "오산시", 37.149887, 127.077462),
            subregion("41", "경기", "이천시", 37.272343, 127.435034),
            subregion("41", "경기", "안성시", 37.007875, 127.279712),
            subregion("41", "경기", "구리시", 37.594312, 127.129565),
            subregion("41", "경기", "의왕시", 37.344880, 126.968279),
            subregion("41", "경기", "포천시", 37.894915, 127.200355),
            subregion("41", "경기", "양평군", 37.491755, 127.487586),
            subregion("41", "경기", "여주시", 37.298324, 127.637444),
            subregion("41", "경기", "동두천시", 37.903519, 127.060501),
            subregion("41", "경기", "과천시", 37.429217, 126.987664),
            subregion("41", "경기", "가평군", 37.831508, 127.509542),
            subregion("41", "경기", "연천군", 38.096548, 127.074868),
            // 부산광역시 (16개 구·군)
            subregion("26", "부산", "중구", 35.106609, 129.032315),
            subregion("26", "부산", "서구", 35.097924, 129.024278),
            subregion("26", "부산", "동구", 35.129344, 129.045428),
            subregion("26", "부산", "영도구", 35.091212, 129.067881),
            subregion("26", "부산", "부산진구", 35.162802, 129.053166),
            subregion("26", "부산", "동래구", 35.204841, 129.083625),
            subregion("26", "부산", "남구", 35.136578, 129.084276),
            subregion("26", "부산", "북구", 35.197242, 128.990342),
            subregion("26", "부산", "해운대구", 35.163106, 129.163590),
            subregion("26", "부산", "사하구", 35.104451, 128.974815),
            subregion("26", "부산", "금정구", 35.242974, 129.092161),
            subregion("26", "부산", "강서구", 35.212231, 128.980597),
            subregion("26", "부산", "연제구", 35.176504, 129.079789),
            subregion("26", "부산", "수영구", 35.145615, 129.113142),
            subregion("26", "부산", "사상구", 35.152640, 128.991299),
            subregion("26", "부산", "기장군", 35.244600, 129.222312),
            // 대구광역시 (9개 구·군)
            subregion("27", "대구", "중구", 35.869346, 128.606174),
            subregion("27", "대구", "동구", 35.886827, 128.635558),
            subregion("27", "대구", "서구", 35.871941, 128.559158),
            subregion("27", "대구", "남구", 35.846013, 128.597723),
            subregion("27", "대구", "북구", 35.885865, 128.582892),
            subregion("27", "대구", "수성구", 35.858178, 128.630562),
            subregion("27", "대구", "달서구", 35.829871, 128.532743),
            subregion("27", "대구", "달성군", 35.774677, 128.431314),
            subregion("27", "대구", "군위군", 36.242826, 128.572792),
            // 인천광역시 (10개 구·군)
            subregion("28", "인천", "중구", 37.473849, 126.621660),
            subregion("28", "인천", "동구", 37.473851, 126.643252),
            subregion("28", "인천", "미추홀구", 37.463692, 126.650297),
            subregion("28", "인천", "연수구", 37.410164, 126.678266),
            subregion("28", "인천", "남동구", 37.447295, 126.731526),
            subregion("28", "인천", "부평구", 37.507042, 126.721851),
            subregion("28", "인천", "계양구", 37.537442, 126.737743),
            subregion("28", "인천", "서구", 37.545494, 126.675978),
            subregion("28", "인천", "강화군", 37.746479, 126.487977),
            subregion("28", "인천", "옹진군", 37.446539, 126.636829),
            // 광주광역시 (5개 구)
            subregion("29", "광주", "동구", 35.146142, 126.923093),
            subregion("29", "광주", "서구", 35.152028, 126.889598),
            subregion("29", "광주", "남구", 35.132919, 126.902448),
            subregion("29", "광주", "북구", 35.174115, 126.912054),
            subregion("29", "광주", "광산구", 35.139554, 126.793644),
            // 대전광역시 (5개 구)
            subregion("30", "대전", "동구", 36.312040, 127.454860),
            subregion("30", "대전", "중구", 36.325830, 127.421381),
            subregion("30", "대전", "서구", 36.355391, 127.383819),
            subregion("30", "대전", "유성구", 36.362255, 127.356131),
            subregion("30", "대전", "대덕구", 36.346684, 127.415660),
            // 울산광역시 (5개 구·군)
            subregion("31", "울산", "중구", 35.569458, 129.332792),
            subregion("31", "울산", "남구", 35.543819, 129.330150),
            subregion("31", "울산", "동구", 35.504870, 129.416603),
            subregion("31", "울산", "북구", 35.582452, 129.361157),
            subregion("31", "울산", "울주군", 35.522234, 129.242429),
        )

    private val remainingSidoRegions: List<KmaRegion> =
        listOf(
            sidoRegion("세종", sejong),
            sidoRegion("강원", gangwon),
            sidoRegion("충북", chungbuk),
            sidoRegion("충남", chungnam),
            sidoRegion("전북", jeonbuk),
            sidoRegion("전남", jeonnam),
            sidoRegion("경북", gyeongbuk),
            sidoRegion("경남", gyeongnam),
            sidoRegion("제주", jeju),
        )

    private val allSupportedRegions: List<KmaRegion> = subregions + remainingSidoRegions

    // (시도 canonicalCode, 구·군 이름) -> KmaGrid
    private val bySidoAndSubregion: Map<Pair<String, String>, KmaGrid> =
        subregions.associate { region ->
            val sidoCode = region.grid.canonicalCode.substringBefore(":")
            (sidoCode to region.name) to region.grid
        }

    fun supportedRegions(): List<KmaRegion> = allSupportedRegions

    fun resolve(regionCode: String): KmaGrid? {
        val trimmed = regionCode.trim()
        if (trimmed.isEmpty()) return null

        val tokens = trimmed.split(WHITESPACE_REGEX)
        if (tokens.size >= 2) {
            return resolveSubregion(tokens[0], tokens[1])
        }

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

    private fun resolveSubregion(
        sidoToken: String,
        subregionToken: String,
    ): KmaGrid? {
        val sidoGrid = byAlias[sidoToken.uppercase()] ?: bySidoCode[sidoToken] ?: return null
        if (subregionToken == ALL_SUBREGION_LABEL) {
            return sidoGrid
        }
        return bySidoAndSubregion[sidoGrid.canonicalCode to subregionToken]
    }

    private const val ALL_SUBREGION_LABEL = "전체"
    private val WHITESPACE_REGEX = Regex("\\s+")
}
