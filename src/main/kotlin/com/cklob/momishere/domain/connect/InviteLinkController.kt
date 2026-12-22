package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.auth.MemberLanguage
import io.swagger.v3.oas.annotations.Hidden
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

@Hidden
@RestController
class InviteLinkController(
    private val inviteLinkProperties: InviteLinkProperties,
    private val connectService: ConnectService,
) {
    @GetMapping(
        value = ["/.well-known/apple-app-site-association"],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    fun appleAppSiteAssociation(): ResponseEntity<Map<String, Any>> {
        val body = buildAppleAppSiteAssociation(inviteLinkProperties) ?: return ResponseEntity.notFound().build()
        return ResponseEntity
            .ok()
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
    }

    @GetMapping(
        value = ["/.well-known/assetlinks.json"],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    fun androidAssetLinks(): ResponseEntity<List<Map<String, Any>>> {
        val body = buildAndroidAssetLinks(inviteLinkProperties) ?: return ResponseEntity.notFound().build()
        return ResponseEntity
            .ok()
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
    }

    @GetMapping(
        value = ["/invite/{code}"],
        produces = [MediaType.TEXT_HTML_VALUE],
    )
    fun inviteLandingPage(
        @PathVariable code: String,
    ): ResponseEntity<String> {
        val status = connectService.getInvitePageStatus(code)
        val httpStatus =
            when (status) {
                InvitePageStatus.VALID -> HttpStatus.OK
                InvitePageStatus.NOT_FOUND -> HttpStatus.NOT_FOUND
                InvitePageStatus.EXPIRED, InvitePageStatus.ACCEPTED, InvitePageStatus.REJECTED -> HttpStatus.GONE
            }
        val relation = if (status == InvitePageStatus.VALID) connectService.getInviteRelation(code) else null
        val language = connectService.getInviteLanguage(code) ?: MemberLanguage.KO
        val html = renderInviteLandingHtml(code, status, inviteLinkProperties, relation, language)
        return ResponseEntity
            .status(httpStatus)
            .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
            .cacheControl(CacheControl.noStore())
            .header("X-Robots-Tag", "noindex, nofollow")
            .body(html)
    }
}
