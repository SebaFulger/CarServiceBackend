package com.carservice.legal;

import java.time.LocalDate;
import java.util.List;

/** @param draft until a lawyer has approved this version and everything that differs for each server is filled in */
record LegalDocumentResponse(
        LegalDocumentKind document, LocalDate version, boolean draft, String title, List<LegalSection> sections) {}
