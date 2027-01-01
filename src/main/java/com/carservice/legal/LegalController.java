package com.carservice.legal;

import com.carservice.common.Language;
import com.carservice.common.openapi.Refuses;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The legal texts, for anyone, and their acceptance, for owners. */
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
class LegalController {

    private final LegalTexts texts;
    private final TermsService terms;

    LegalController(LegalTexts texts, TermsService terms) {
        this.texts = texts;
        this.terms = terms;
    }

    @PermitAll
    @GetMapping("/legal/{document}")
    LegalDocumentResponse getLegalDocument(@PathVariable LegalDocumentKind document, @RequestParam Language language) {
        return texts.find(document, language);
    }

    @RolesAllowed("OWNER")
    @PutMapping("/shop/terms")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(409)
    void acceptTerms(@AuthenticationPrincipal SignedInUser me, @Valid @RequestBody AcceptTermsRequest request) {
        terms.accept(me, request.version());
    }
}
