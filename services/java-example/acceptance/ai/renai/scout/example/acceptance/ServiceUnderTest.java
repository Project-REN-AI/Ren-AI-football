// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.acceptance;

import ai.renai.scout.example.JavaExampleApplication;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;

@CucumberContextConfiguration
@SpringBootTest(classes = JavaExampleApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
class ServiceUnderTest {}
