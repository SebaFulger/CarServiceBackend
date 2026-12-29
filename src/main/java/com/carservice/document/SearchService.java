package com.carservice.document;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class SearchService {

    private final SearchQueries queries;

    SearchService(SearchQueries queries) {
        this.queries = queries;
    }

    @Transactional(readOnly = true)
    SearchResultsResponse find(String text) {
        return new SearchResultsResponse(
                queries.findCustomers(text), queries.findVehicles(text), queries.findServiceRecords(text));
    }
}
