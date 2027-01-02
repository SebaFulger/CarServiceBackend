package com.carservice.legal;

import static java.util.stream.Collectors.toMap;

import com.carservice.common.Language;
import com.carservice.common.text.Placeholders;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * The legal texts as they count on this server (ADR 0031). All of them are a draft until nothing is missing any more, so the
 * mark can be forgotten in neither direction: a changed text is a draft again by itself.
 */
@Component
class LegalTexts {

    private static final Logger log = LoggerFactory.getLogger(LegalTexts.class);

    /** By the name in the text. The others are only needed by a server that uses them. */
    private static final Map<String, String> ALWAYS_NEEDED = Map.of(
            "operator", "APP_LEGAL_OPERATOR",
            "taxId", "APP_LEGAL_TAXID",
            "registry", "APP_LEGAL_REGISTRY",
            "address", "APP_LEGAL_ADDRESS",
            "email", "APP_LEGAL_EMAIL",
            "hosting", "APP_LEGAL_HOSTING",
            "mailProvider", "APP_LEGAL_MAILPROVIDER");

    private final Map<LegalDocumentKind, Map<Language, LegalDocumentResponse>> documents =
            new EnumMap<>(LegalDocumentKind.class);
    private final boolean draft;

    LegalTexts(LegalFiles files, LegalProperties settings, List<UsedProcessors> used) {
        Map<LegalDocumentKind, Map<Language, LegalFile>> texts = Arrays.stream(LegalDocumentKind.values())
                .collect(toMap(kind -> kind, kind -> inEveryLanguage(files, kind)));
        Set<Processor> processors = EnumSet.noneOf(Processor.class);
        used.forEach(some -> processors.addAll(some.find()));
        // The API knows neither who copies its backups nor whether the web app reports errors. Whoever fills in the
        // name does.
        if (StringUtils.hasText(settings.backups())) {
            processors.add(Processor.BACKUPS);
        }
        if (StringUtils.hasText(settings.errorReports())) {
            processors.add(Processor.ERRORS);
        }
        List<String> missing = findMissing(texts, settings, processors);
        draft = !missing.isEmpty();
        if (draft) {
            log.warn("The legal texts are a draft, and nobody is asked to accept them. Missing: {}", missing);
        }
        texts.forEach((kind, ofKind) -> {
            Map<Language, LegalDocumentResponse> filled = new EnumMap<>(Language.class);
            ofKind.forEach((language, file) ->
                    filled.put(language, fill(kind, file, processors, valuesIn(language, settings))));
            documents.put(kind, filled);
        });
    }

    LegalDocumentResponse find(LegalDocumentKind kind, Language language) {
        return documents.get(kind).get(language);
    }

    /** Of the terms and the processing agreement, which are accepted together. Empty as long as they are a draft. */
    Optional<LocalDate> versionToAccept() {
        return draft
                ? Optional.empty()
                : Stream.of(LegalDocumentKind.TERMS, LegalDocumentKind.DATA_PROCESSING)
                        .map(kind -> find(kind, Language.RO).version())
                        .max(LocalDate::compareTo);
    }

    private static Map<Language, LegalFile> inEveryLanguage(LegalFiles files, LegalDocumentKind kind) {
        Map<Language, LegalFile> found = Arrays.stream(Language.values())
                .collect(toMap(language -> language, language -> files.read(kind, language)));
        if (found.values().stream().map(LegalFile::version).distinct().count() > 1) {
            throw new IllegalStateException("The version of " + kind + " is not the same in every language");
        }
        return found;
    }

    private static List<String> findMissing(
            Map<LegalDocumentKind, Map<Language, LegalFile>> texts,
            LegalProperties settings,
            Set<Processor> processors) {
        List<String> missing = new ArrayList<>();
        settings.placeholders().forEach((name, value) -> {
            if (ALWAYS_NEEDED.containsKey(name) && !StringUtils.hasText(value)) {
                missing.add(ALWAYS_NEEDED.get(name));
            }
        });
        if (processors.contains(Processor.STORAGE) && !StringUtils.hasText(settings.storage())) {
            missing.add("APP_LEGAL_STORAGE");
        }
        if (processors.contains(Processor.ERRORS) && !StringUtils.hasText(settings.errorReports())) {
            missing.add("APP_LEGAL_ERRORREPORTS");
        }
        List<LegalFile> files = texts.values().stream()
                .flatMap(ofKind -> ofKind.values().stream())
                .toList();
        LocalDate newest =
                files.stream().map(LegalFile::version).max(LocalDate::compareTo).orElseThrow();
        if (!newest.equals(settings.approved())) {
            // A later one would approve texts that nobody has written yet.
            String instead = settings.approved() == null ? "" : ", and not of " + settings.approved();
            missing.add("APP_LEGAL_APPROVED of " + newest + ", which is the newest text" + instead);
        }
        if (files.stream().anyMatch(LegalFile::hasOpenQuestions)) {
            missing.add("answers to the questions in the texts");
        }
        return missing;
    }

    private static Map<String, String> valuesIn(Language language, LegalProperties settings) {
        String missing = switch (language) {
            case RO -> "[necompletat]";
            case EN -> "[not filled in]";
        };
        return settings.placeholders().entrySet().stream()
                .collect(toMap(
                        Map.Entry::getKey,
                        entry -> StringUtils.hasText(entry.getValue()) ? entry.getValue() : missing));
    }

    private LegalDocumentResponse fill(
            LegalDocumentKind kind, LegalFile file, Set<Processor> processors, Map<String, String> values) {
        UnaryOperator<String> fill = text -> Placeholders.fill(text, values);
        // A name that nobody knows is a mistake also in a line that this server leaves out.
        file.lines().forEach(line -> fill.apply(line.text()));
        List<LegalSection> sections = file.sections(processors::contains).stream()
                .map(section -> new LegalSection(
                        section.heading(),
                        section.blocks().stream().map(block -> block.with(fill)).toList()))
                .toList();
        return new LegalDocumentResponse(kind, file.version(), draft, file.title(), sections);
    }
}
