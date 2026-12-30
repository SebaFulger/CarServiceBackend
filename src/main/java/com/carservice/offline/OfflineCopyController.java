package com.carservice.offline;

import com.carservice.common.openapi.AnswersWith;
import com.carservice.common.web.Answers;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ETag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/offline-copy", produces = MediaType.APPLICATION_JSON_VALUE)
class OfflineCopyController {

    private final OfflineCopyService copies;

    OfflineCopyController(OfflineCopyService copies) {
        this.copies = copies;
    }

    /** The state is read first. Whatever changes after that is in this copy or not, and gives the next answer a new tag. */
    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping
    @AnswersWith(value = OfflineCopy.class, unlessKnown = true)
    void getOfflineCopy(
            @AuthenticationPrincipal SignedInUser me,
            @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) @Size(max = 100) String known,
            HttpServletResponse response)
            throws IOException {
        var state = new ETag(copies.stateOf(me), false);
        if (isKnown(state, known)) {
            response.setHeader(HttpHeaders.ETAG, state.formattedTag());
            response.setStatus(HttpStatus.NOT_MODIFIED.value());
        } else {
            copies.write(me, () -> {
                response.setHeader(HttpHeaders.ETAG, state.formattedTag());
                return Answers.unbuffered(response, MediaType.APPLICATION_JSON_VALUE);
            });
        }
    }

    /** nginx compresses the answer, and then calls the tag a weak one. It is still the same copy. */
    private static boolean isKnown(ETag state, @Nullable String known) {
        return known != null && ETag.parse(known).stream().anyMatch(tag -> tag.compare(state, false));
    }
}
