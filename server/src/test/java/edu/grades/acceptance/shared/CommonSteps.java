package edu.grades.acceptance.shared;

import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;

import static org.assertj.core.api.Assertions.assertThat;

public class CommonSteps {
    private final AcceptanceCase scenario;

    public CommonSteps(AcceptanceCase scenario) {
        this.scenario = scenario;
    }

    @Before(order = 0)
    public void begin() {
        scenario.begin();
    }

    @After(order = 0)
    public void rollBack() {
        scenario.rollBack();
    }

    @Given("教师 {string}（王老师）已登录")
    public void wangSignedIn(String username) {
        assertThat(username).isEqualTo("T1001");
        assertThat(scenario.teacher()).isNotNull();
    }

    @Then("响应状态码为 {int}")
    public void responseStatus(int status) {
        assertThat(scenario.status()).isEqualTo(status);
    }

    @Then("错误码为 {string}")
    public void errorCode(String code) {
        assertThat(scenario.result().path("code").asText()).isEqualTo(code);
    }
}
