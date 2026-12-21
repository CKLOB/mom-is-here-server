package com.cklob.momishere.domain.knowhow

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springdoc.core.annotations.ParameterObject
import org.springframework.data.web.PagedModel
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "생활 지식")
@RestController
@RequestMapping("/v1/knowledge-documents")
class KnowledgeController(
    private val knowledgeService: KnowledgeService,
) {
    @Operation(
        summary = "생활 지식 목록 조회",
        description = "분류와 키워드로 생활 지식을 찾습니다. 최근 확인 날짜가 늦은 문서부터 돌려줍니다.",
    )
    @GetMapping
    fun query(
        @ParameterObject @Valid @ModelAttribute reqDto: QueryKnowledgeReqDto,
    ): PagedModel<KnowledgeResDto> = PagedModel(knowledgeService.query(reqDto))
}
