package com.carservice.common.error;

import com.carservice.common.web.RequestIdFilter;
import com.carservice.common.web.SecurityHeadersFilter;
import java.io.IOException;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ErrorReportValve;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Gives the common body to what Tomcat refuses before any filter runs: an encoded slash in the path, an oversized
 * header, a request line it cannot read. It would send an HTML page without a request id.
 */
@Component
class TomcatErrorReport implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {

    private final JsonMapper json;

    TomcatErrorReport(JsonMapper json) {
        this.json = json;
    }

    @Override
    public void customize(TomcatServletWebServerFactory factory) {
        factory.addContextCustomizers(
                context -> context.getParent().getPipeline().addValve(new JsonReport()));
    }

    private final class JsonReport extends ErrorReportValve {

        @Override
        protected void report(Request request, Response response, Throwable failure) {
            boolean answered = response.getStatus() < 400 || response.getContentWritten() > 0;
            if (answered || !response.setErrorReported()) {
                return;
            }
            String requestId = RequestIdFilter.idOf(request);
            ApiError error = ApiError.ofStatus(response.getStatus(), requestId);
            response.setStatus(error.status());
            response.setHeader(RequestIdFilter.HEADER, requestId);
            SecurityHeadersFilter.addTo(request, response);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            try {
                response.getReporter().write(json.writeValueAsString(error));
                response.finishResponse();
            } catch (IOException e) {
                container.getLogger().debug("The client closed the connection", e);
            }
        }
    }
}
