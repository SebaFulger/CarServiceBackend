package com.carservice.support;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Everything the database holds for one shop, read past the tenant filter. Proves that a request changed nothing. */
public final class ShopRows {

    private final JdbcClient jdbc;

    ShopRows(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** One line per row, from every table with a shop_id. A new table is included without anyone thinking of it. */
    public List<String> of(UUID shop) {
        return Stream.concat(
                        rows("shops", "id", shop).stream(),
                        tablesOfTenants().stream().flatMap(table -> rows(table, "shop_id", shop).stream()))
                .toList();
    }

    private List<String> rows(String table, String shopColumn, UUID shop) {
        return jdbc.sql("SELECT '%1$s ' || to_jsonb(t)::text FROM %1$s t WHERE %2$s = ? ORDER BY id"
                        .formatted(table, shopColumn))
                .param(shop)
                .query(String.class)
                .list();
    }

    private List<String> tablesOfTenants() {
        return jdbc.sql("""
                        SELECT table_name FROM information_schema.columns
                        WHERE table_schema = 'public' AND column_name = 'shop_id' ORDER BY table_name""").query(String.class).list();
    }
}
