package com.carservice.message;

import com.carservice.common.openapi.Refuses;
import com.carservice.common.web.LinkRequest;
import jakarta.annotation.security.PermitAll;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** For whoever has a message, without an account. */
@RestController
@RequestMapping(path = "/api/v1/messages/link", produces = MediaType.APPLICATION_JSON_VALUE)
class MessageLinkController {

    private final MessageLinks links;

    MessageLinkController(MessageLinks links) {
        this.links = links;
    }

    @PermitAll
    @PostMapping("/lookup")
    @Refuses(404)
    MessageLinkResponse lookUpMessageLink(@Valid @RequestBody LinkRequest request) {
        return links.lookUp(request.token());
    }

    @PermitAll
    @PostMapping("/stop")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses({404, 429})
    void stopMessages(@Valid @RequestBody LinkRequest request) {
        links.stop(request.token());
    }
}
