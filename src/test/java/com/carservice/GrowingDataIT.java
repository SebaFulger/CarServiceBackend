package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.IntegrationTest;
import com.carservice.support.RegisteredEndpoints;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Why no request can take more memory the more data a shop has. All shops share the memory of the API, and at 600 requests a
 * minute one person writes hundreds of thousands of rows in a day.
 *
 * <p>This list proves nothing by itself. It is here so that whoever adds an endpoint has to give a reason, and whoever
 * reviews it can doubt it. {@link LargeDataIT} and GiverRepositoryIT try the ones that were wrong once.
 */
@IntegrationTest
class GrowingDataIT {

    /** What it reads or changes in the memory of the API. What the database does by itself can take time, not memory. */
    private static final String REASONS = """
            GET /health                          | one row
            GET /features                        | one row
            GET /legal/{document}                | none, the texts are read at the start
            POST /auth/register                  | a fixed few rows
            POST /auth/register/lookup           | a fixed few rows
            POST /auth/register/confirm          | a fixed few rows
            POST /auth/password-reset            | a fixed few rows
            POST /auth/password-reset/confirm    | sessions end in one statement
            POST /auth/email-change/lookup       | a fixed few rows
            POST /auth/email-change/confirm      | a fixed few rows
            POST /auth/invitations/lookup        | a fixed few rows
            POST /auth/invitations/accept        | a fixed few rows
            GET /auth/csrf                       | a fixed few rows
            POST /auth/login                     | a fixed few rows
            POST /auth/mobile/login              | a fixed few rows
            POST /auth/refresh                   | a fixed few rows
            POST /auth/logout                    | a fixed few rows
            POST /auth/mobile/refresh            | a fixed few rows
            POST /auth/mobile/logout             | a fixed few rows
            GET /users/me                        | a fixed few rows
            PUT /users/me                        | a fixed few rows
            POST /users/me/email-change          | a fixed few rows
            PUT /users/me/password               | sessions end in one statement
            POST /users/me/deletion              | sessions, links, invitations, appointments and time off go in one statement each
            PUT /users/me/push-device            | a fixed few rows
            DELETE /users/me/push-device         | a fixed few rows
            GET /users                           | a page
            GET /users/{id}                      | a fixed few rows
            PUT /users/{id}                      | sessions, appointments and time off change in one statement each, and a shop sends 20 invitations a day
            DELETE /users/{id}                   | sessions, appointments and time off change in one statement each, and a shop sends 20 invitations a day
            GET /invitations                     | a page
            POST /invitations                    | a fixed few rows
            DELETE /invitations/{id}             | a fixed few rows
            GET /shop                            | a fixed few rows
            PUT /shop                            | a fixed few rows
            PUT /shop/terms                      | a fixed few rows
            POST /shop/closure                   | sessions end in one statement, and only owners get an email
            DELETE /shop/logo                    | a fixed few rows
            PUT /uploads/logo                    | the database adds up the sizes
            POST /uploads/attachments            | the database adds up the sizes
            GET /attachments                     | a page
            DELETE /attachments/{id}             | a fixed few rows
            GET /customers                       | a page
            POST /customers                      | a fixed few rows
            GET /customers/{id}                  | a fixed few rows
            PUT /customers/{id}                  | a fixed few rows
            POST /customers/{id}/archive         | a fixed few rows
            POST /customers/{id}/restore         | a fixed few rows
            GET /customers/{id}/erasure          | the database counts
            POST /customers/{id}/erasure         | the database counts and erases, and only owners get an email. Locks the few colleagues who are busy with them
            GET /customers/{id}/export           | written while it is read, 100 jobs at a time
            GET /vehicles                        | a page
            POST /vehicles                       | a fixed few rows
            GET /vehicles/{id}                   | a fixed few rows
            PUT /vehicles/{id}                   | 200 rules and its 500 newest mileages
            DELETE /vehicles/{id}                | files, links, jobs and appointments go in one statement each. Locks the few colleagues who are busy with it
            POST /vehicles/vin-check             | a fixed few rows
            PUT /vehicles/{id}/customer          | links, past work and appointments change in one statement each, and the next 100 appointments are announced. Locks the few colleagues who are busy with it
            GET /vehicles/{id}/maintenance       | the 200 that are due first
            PUT /vehicles/{id}/maintenance/{jobTemplateId} | 200 rules and the 500 newest mileages of the vehicle
            DELETE /vehicles/{id}/maintenance/{jobTemplateId} | a fixed few rows
            GET /appointments                    | 1,000 appointments, 1,000 times off and 200 colleagues
            POST /appointments                   | a fixed few rows
            GET /appointments/{id}               | a fixed few rows
            PUT /appointments/{id}               | a fixed few rows
            POST /time-off                       | a fixed few rows
            DELETE /time-off/{id}                | a fixed few rows
            GET /shop/settings                   | seven days
            PUT /shop/settings                   | seven days
            GET /shop/settings/messages          | twelve sentences
            GET /appointments/{id}/outlook       | what has left about one appointment, which the limits of a day bound, and 20 former customers
            GET /vehicles/{id}/outlook           | 200 kinds of work at most, and 61 days for each. Every number of the limits is read once
            GET /customers/{id}/reach            | the database finds the last stop
            GET /reminders                       | a page, of 5,000 due days of each kind at most. Of what was said three messages for each
            POST /vehicles/{id}/told             | 200 kinds of work of one vehicle at most, and its messages that wait. 1,000 calls in a day
            GET /messages                        | a page
            POST /messages/link/lookup           | a fixed few rows
            POST /messages/link/stop             | 200 customers with the same address at a time. Messages that wait change in one statement
            GET /today                           | of vehicles as for the list of due ones. The database adds up jobs
            GET /reports/work                    | 13 months, ten types and ten customers. The database counts
            GET /service-records                 | a page
            POST /service-records                | one with at most 50 lines, 200 rules and the 500 newest mileages of its vehicle
            GET /service-records/{id}            | one with at most 50 lines
            PUT /service-records/{id}            | the same as a new one
            DELETE /service-records/{id}         | files and links go in one statement each. Rules and mileages as for a new one
            GET /vehicles/{id}/report.pdf        | the 500 newest jobs
            GET /service-records/{id}/report.pdf | one with at most 50 lines
            GET /job-templates                   | a page of those with at most 50 lines
            POST /job-templates                  | one with at most 50 lines
            GET /job-templates/{id}              | one with at most 50 lines
            PUT /job-templates/{id}              | one with at most 50 lines
            DELETE /job-templates/{id}           | one with at most 50 lines. Its rules go in one statement
            GET /share-links                     | a page
            POST /share-links                    | a fixed few rows
            DELETE /share-links/{id}             | a fixed few rows
            POST /share/report                   | the 500 newest jobs
            POST /share/report.pdf               | the 500 newest jobs
            GET /exports/customers.csv           | written while it is read, 500 rows at a time
            GET /exports/vehicles.csv            | written while it is read, 500 rows at a time
            GET /exports/service-records.csv     | written while it is read, 500 rows at a time
            GET /search                          | the first five of each kind
            GET /offline-copy                    | written while it is read, 200 vehicles or appointments or 25 jobs at a time. The database sums up its state
            GET /audit-log                       | a page
            POST /admin/sessions                 | a fixed few rows
            DELETE /admin/sessions/current       | a fixed few rows
            GET /admin/shops                     | a page
            GET /admin/shops/{id}                | the database counts
            POST /admin/shops/{id}/suspend       | sessions end in one statement
            POST /admin/shops/{id}/reactivate    | a fixed few rows
            POST /admin/shops/{id}/messages/block | a fixed few rows
            POST /admin/shops/{id}/messages/allow | a fixed few rows
            GET /admin/features                  | the last ten changes of each
            PUT /admin/features/{feature}        | the last ten changes
            """;

    @Autowired
    private RegisteredEndpoints endpoints;

    @Test
    void hasAReasonForEveryEndpoint() {
        assertThat(REASONS.lines().map(line -> line.split(" *\\| ")[0]))
                .containsExactlyInAnyOrderElementsOf(endpoints.names());
        assertThat(REASONS.lines()).allMatch(line -> line.matches(".+ \\| .+"));
    }
}
