plugins {
    kotlin("jvm") version "2.2.21"
    kotlin("plugin.spring") version "2.2.21"
    kotlin("plugin.jpa") version "2.2.21"
    id("org.springframework.boot") version "3.5.16"
    id("io.spring.dependency-management") version "1.1.7"
    id("org.jlleitschuh.gradle.ktlint") version "14.2.0"
    id("org.openapi.generator") version "7.14.0"
}

group = "com.cklob"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.security:spring-security-oauth2-jose")
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:2.8.9")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("io.jsonwebtoken:jjwt-api:0.12.6")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:0.12.6")
    runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.12.6")
    implementation("com.google.firebase:firebase-admin:9.12.0")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
    }
}

allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

// AI 서비스 클라이언트 (ai ADR 0002 §5). 스키마 원천은 mom-is-here-ai의 openapi.json이다.
// 고정한 커밋: CKLOB/mom-is-here-ai@c05c93bf132aba208b26b9113dd502c63f6a447f5c394389d6bd2a0f3ce95033 (develop).
// 공유 팁 자동 판정(/v1/tips/moderation)만 mom-is-here-ai@1dc59bc969f3d9a5c49ddac360a0393c6bf0cac2 (main)에서 더했다 (#208).
// 요리 추천의 시간 조건, 제외할 요리, 가족이 적은 조리 시간(/v1/recipes)만 mom-is-here-ai@7ae41bb3048b61db3ae326b04210e0cbb3b5ae1664d1c480d67d13a07a0892ab (develop)에서 더했다 (#228).
// 생활 정보(lifeContext)와 통화 요약(/v1/call-summaries)만 mom-is-here-ai@7983666b25fa7def5b95527d173aaf5d4c6973985b61d1acd8371045245b60a6에서 더했다 (#227).
// 질문에 맞춰 더 찾은 기록(lifeContext.lookup)만 mom-is-here-ai@61e343aafffeb0c75e5ccb5f64deaf82486b222079c119f7bb9908a322b4e2f6에서 더했다 (#227).
// 오래 기억할 사실(remember, memories, MemoryFact)만 mom-is-here-ai@cf7fd1a91831d63c3c58ed5531de5d74dff0479307902166dedeaa77930b4371에서 더했다 (#227).
// 이 커밋은 아직 머지되지 않은 mom-is-here-ai#189의 head다. 머지되면 develop의 커밋으로 바꾼다.
// 요리마다 쓴 재료(usedIngredients)와 음식이 아닌 재료(notFoodIngredients)만 mom-is-here-ai@3fd3da58b3db15dcf51a2c743d8c4eac712c2064fac1e75214f501ec04c80fab에서 더했다 (#269).
// 통화 요약의 가족 글 근거(CallMemo.familyItemIds)만 mom-is-here-ai@c910d0693a690eb5159a6535adbfc20c7f8ae47f0fc726a4c8b6fb000ec552e1에서 더했다 (#227).
// 이 커밋도 아직 머지되지 않은 mom-is-here-ai#213의 head다. 머지되면 develop의 커밋으로 바꾼다.
// 말로 시킨 일(/v1/actions/plan, ChatRequest.actionResults)만 mom-is-here-ai@277e6e4c2df0ab7cf2406d889290b7ac0fc0503b5c3361ea1def71b6af713f3f (develop)에서 더했다 (#276).
// 5개를 넘게 시켰는지(PlanResponse.truncated, ChatRequest.actionsTruncated)만 mom-is-here-ai@3152bca09cfd5eebd4ce693ea5861c4ce630d3813f1cf74fc15361ac34baee0e (develop)에서 더했다 (#281).
// 말로 물은 앱의 기록(LifeLookup.records, LifeRecords)은 server가 먼저 정한 계약이다 (#289). AI 레포에 들어가면 그 커밋을 적는다.
// 웹에서 찾아도 되는지(ChatRequest.canSearch)는 server와 AI가 함께 정한 계약이다 (#310). AI 레포(mom-is-here-ai#251)에 들어가면 그 커밋을 적는다.
// 올릴 때는 그 커밋의 openapi.json으로 src/main/openapi/ai-openapi.json을 바꾸고 위 커밋을 고친다.
val aiClientDir = layout.buildDirectory.dir("generated/ai-client")

openApiGenerate {
    generatorName = "kotlin"
    library = "jvm-spring-restclient"
    inputSpec =
        layout.projectDirectory
            .file("src/main/openapi/ai-openapi.json")
            .asFile.path
    outputDir = aiClientDir.get().asFile.path
    packageName = "com.cklob.momishere.global.ai.client"
    // SSE 응답의 itemSchema(OpenAPI 3.2)를 3.1 검증기가 오류로 본다. 생성에는 영향이 없다.
    // validateSpec = false는 기본값 skipValidateSpec = false에 덮여 쓰이므로 이 옵션으로 끈다.
    skipValidateSpec = true
    configOptions =
        mapOf(
            "serializationLibrary" to "jackson",
            "useSpringBoot3" to "true",
            "enumPropertyNaming" to "UPPERCASE",
        )
    globalProperties =
        mapOf(
            "models" to "",
            "apis" to "",
            "supportingFiles" to "",
            "modelDocs" to "false",
            "apiDocs" to "false",
            "modelTests" to "false",
            "apiTests" to "false",
        )
}

sourceSets.main {
    // builtBy로 컴파일·ktlint 등 이 소스를 읽는 모든 태스크가 생성 뒤에 돈다.
    kotlin.srcDir(files(aiClientDir.map { it.dir("src/main/kotlin") }).builtBy(tasks.openApiGenerate))
}

ktlint {
    filter { exclude { it.file.path.contains("generated") } }
}

tasks.withType<Test> {
    useJUnitPlatform()
}
