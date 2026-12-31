package com.carservice.report;

import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import java.time.LocalDate;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
class NumbersController {

    private final NumbersService numbers;

    NumbersController(NumbersService numbers) {
        this.numbers = numbers;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/today")
    TodayResponse getToday(@AuthenticationPrincipal SignedInUser me) {
        return numbers.today(me);
    }

    @RolesAllowed({"OWNER", "READ_ONLY"})
    @GetMapping("/reports/work")
    WorkReportResponse getWorkReport(@RequestParam LocalDate from, @RequestParam LocalDate to) {
        return numbers.report(from, to);
    }
}
