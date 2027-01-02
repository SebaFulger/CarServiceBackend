package com.carservice.support;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;
import org.junit.jupiter.params.ParameterizedTest;

/** Maven prints only the number of a parameterized case. Nobody should have to count the rows of a table to find it. */
class FailuresNameTheirCase implements TestExecutionExceptionHandler {

    @Override
    public void handleTestExecutionException(ExtensionContext test, Throwable failure) throws Throwable {
        if (!test.getRequiredTestMethod().isAnnotationPresent(ParameterizedTest.class)) {
            throw failure;
        }
        var named = new AssertionError(test.getDisplayName() + "\n" + failure.getMessage(), failure);
        // Maven takes the line it shows from here.
        named.setStackTrace(failure.getStackTrace());
        throw named;
    }
}
