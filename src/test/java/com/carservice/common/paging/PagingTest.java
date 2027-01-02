package com.carservice.common.paging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

class PagingTest {

    private enum Field implements SortField {
        CREATED_AT("createdAt", false),
        YEAR("year", true);

        private final String property;
        private final boolean optional;

        Field(String property, boolean optional) {
            this.property = property;
            this.optional = optional;
        }

        @Override
        public String property() {
            return property;
        }

        @Override
        public boolean optional() {
            return optional;
        }
    }

    @Test
    void ordersEqualValuesByIdInTheSameDirection() {
        Pageable page = Paging.page(3, 50, Field.CREATED_AT, SortDirection.DESC);

        assertThat(page.getPageNumber()).isEqualTo(3);
        assertThat(page.getPageSize()).isEqualTo(50);
        assertThat(page.getSort()).isEqualTo(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    }

    @Test
    void putsRowsWithoutAValueLastInBothDirections() {
        assertThat(Paging.page(0, 20, Field.YEAR, SortDirection.ASC).getSort())
                .isEqualTo(Sort.by(Sort.Order.asc("year").nullsLast(), Sort.Order.asc("id")));
        assertThat(Paging.page(0, 20, Field.YEAR, SortDirection.DESC).getSort())
                .isEqualTo(Sort.by(Sort.Order.desc("year").nullsLast(), Sort.Order.desc("id")));
    }
}
