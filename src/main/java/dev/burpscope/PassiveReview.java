package dev.burpscope;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

record PassiveReview(int observations, int routes, int cleartext, int serverErrors, int unanswered) {
    private record Route(String origin, String method, String path) {}

    static PassiveReview from(List<CaptureStore.Row> rows) {
        Set<Route> routes = new HashSet<>();
        int cleartext = 0;
        int serverErrors = 0;
        int unanswered = 0;
        for (CaptureStore.Row row : rows) {
            routes.add(new Route(row.origin(), row.method(), row.path()));
            if (row.origin().startsWith("http://")) {
                cleartext++;
            }
            if (row.status() == null) {
                unanswered++;
            } else if (row.status() >= 500 && row.status() <= 599) {
                serverErrors++;
            }
        }
        return new PassiveReview(rows.size(), routes.size(), cleartext, serverErrors, unanswered);
    }

    String aggregate() {
        return """
                Observed requests: %d
                Distinct origin/method/path combinations: %d
                Requests observed over HTTP: %d
                Responses with a 5xx status: %d
                Requests with no response recorded: %d
                """.formatted(observations, routes, cleartext, serverErrors, unanswered);
    }

    String findings() {
        StringBuilder result = new StringBuilder(aggregate());
        result.append("\nPassive observations\n");
        if (cleartext > 0) {
            result.append("• Review cleartext transport. Confirm whether HTTPS is required for this application.\n");
        }
        if (serverErrors > 0) {
            result.append("• Review 5xx responses with application owners. Status alone cannot establish a cause.\n");
        }
        if (unanswered > 0) {
            result.append("• Check capture completeness for requests with no response recorded.\n");
        }
        if (cleartext == 0 && serverErrors == 0 && unanswered == 0) {
            result.append("No observations matched the built-in review checks.\n");
        }
        return result.toString();
    }
}
