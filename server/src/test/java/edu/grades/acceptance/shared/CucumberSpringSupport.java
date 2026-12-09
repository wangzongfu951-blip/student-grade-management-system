package edu.grades.acceptance.shared;

import edu.grades.GradeApplication;
import edu.grades.TestMySql;
import io.cucumber.spring.CucumberContextConfiguration;
import io.cucumber.spring.ScenarioScope;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

@CucumberContextConfiguration
@SpringBootTest(classes = {GradeApplication.class, CucumberSpringSupport.ScenarioConfiguration.class},
    properties = {"grade.seed-enabled=true", "grade.session-secret=acceptance-only-secret-not-for-production"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
public class CucumberSpringSupport {
    @DynamicPropertySource
    static void mysql(DynamicPropertyRegistry properties) {
        TestMySql.configure(properties);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ScenarioConfiguration {
        @Bean
        @ScenarioScope
        AcceptanceCase acceptanceCase() {
            return new AcceptanceCase();
        }

        @Bean
        AcceptanceClock acceptanceClock() {
            return new AcceptanceClock();
        }
    }

    static class AcceptanceClock extends Clock {
        volatile Instant time = Instant.EPOCH;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(time, zone);
        }

        @Override
        public Instant instant() {
            return time;
        }
    }
}
