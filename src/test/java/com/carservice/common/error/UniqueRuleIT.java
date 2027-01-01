package com.carservice.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.carservice.support.SharedPostgres;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.hibernate.dialect.PostgreSQLDialect;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** What PostgreSQL, its driver and Hibernate really say when two connections want the same hour. */
class UniqueRuleIT {

    @Test
    void findsTheNameOfAnExclusionConstraintWhereHibernateDoesNot() throws Exception {
        DriverManagerDataSource database = SharedPostgres.createDatabase("exclusion");
        // As the application connects. Without the detail the message no longer quotes the row.
        database.setUrl(database.getUrl() + "&logServerErrorDetail=false");
        try (Connection first = open(database);
                Connection second = open(database)) {
            run(first, """
                    CREATE EXTENSION btree_gist;
                    CREATE TABLE appointments (mechanic_id integer, hours int4range,
                        CONSTRAINT ex_appointments_mechanic EXCLUDE USING gist (mechanic_id WITH =, hours WITH &&))""");
            first.commit();

            run(first, "INSERT INTO appointments VALUES (1, '[10,11)')");
            CompletableFuture<Void> waiting =
                    CompletableFuture.runAsync(() -> run(second, "INSERT INTO appointments VALUES (1, '[10,12)')"));
            // Nobody knows yet whether the first one stays.
            assertThatExceptionOfType(TimeoutException.class).isThrownBy(() -> waiting.get(200, TimeUnit.MILLISECONDS));
            first.commit();
            var refused =
                    (PSQLException) catchThrowable(waiting::get).getCause().getCause();

            assertThat(refused.getSQLState()).isEqualTo("23P01");
            assertThat(refused.getMessage()).doesNotContain("[10,12)");
            assertThat(refused.getServerErrorMessage().getConstraint()).isEqualTo("ex_appointments_mechanic");
            String nameByHibernate =
                    new PostgreSQLDialect().getViolatedConstraintNameExtractor().extractConstraintName(refused);
            assertThat(nameByHibernate).isNull();
            assertThat(UniqueRule.brokenBy(new DataIntegrityViolationException(
                            "", new ConstraintViolationException("", refused, nameByHibernate))))
                    .contains(UniqueRule.MECHANIC);
        }
    }

    private static Connection open(DriverManagerDataSource database) throws SQLException {
        Connection connection = database.getConnection();
        connection.setAutoCommit(false);
        return connection;
    }

    private static void run(Connection connection, String sql) {
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
