// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectPackages;
import org.junit.platform.suite.api.Suite;

@Suite(failIfNoTests = false)
@IncludeEngines("cucumber")
@SelectPackages(AcceptanceTest.ACCEPTANCE_PACKAGE)
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = AcceptanceTest.ACCEPTANCE_PACKAGE)
class AcceptanceTest {

  static final String ACCEPTANCE_PACKAGE = "ai.renai.scout.example.acceptance";

  static boolean isInTheAcceptancePackage(String packageName) {
    return packageName.equals(ACCEPTANCE_PACKAGE)
        || packageName.startsWith(ACCEPTANCE_PACKAGE + ".");
  }
}
