package edu.grades.acceptance;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;
import static io.cucumber.junit.platform.engine.Constants.PLUGIN_PROPERTY_NAME;

@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("acceptance/02_class_student.feature")
@ConfigurationParameter(key = GLUE_PROPERTY_NAME,
    value = "edu.grades.acceptance.shared,edu.grades.acceptance.roster")
@ConfigurationParameter(key = PLUGIN_PROPERTY_NAME, value = "summary")
public class RosterAcceptanceTest {}
