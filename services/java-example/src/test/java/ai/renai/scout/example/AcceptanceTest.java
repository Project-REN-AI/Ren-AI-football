// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectPackages;
import org.junit.platform.suite.api.Suite;

@Suite(failIfNoTests = false)
@IncludeEngines("cucumber")
@SelectPackages(AcceptanceBlackBoxTest.ACCEPTANCE_PACKAGE)
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = AcceptanceBlackBoxTest.ACCEPTANCE_PACKAGE)
class AcceptanceTest {}
