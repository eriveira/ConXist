package com.conxist.runs.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

/**
 * Customer data is never logged in full (AGENTS.md): Spring AI's observations stay without prompts, answers, error text
 * and tool content, and its own log stays at WARN, whatever its defaults become. Turning one on fails here first.
 */
class SpringAiContentLoggingTest {

    private static final String[] CONTENT_SWITCHES = {
        "spring.ai.chat.client.observations.log-prompt",
        "spring.ai.chat.client.observations.log-completion",
        "spring.ai.chat.observations.log-prompt",
        "spring.ai.chat.observations.log-completion",
        "spring.ai.chat.observations.include-error-logging",
        "spring.ai.tools.observations.include-content",
        "spring.ai.vectorstore.observations.log-query-response",
    };

    @Test
    void spring_ai_never_logs_or_observes_customer_text() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties settings = yaml.getObject();

        for (String key : CONTENT_SWITCHES) {
            assertThat(settings.getProperty(key)).as(key).isEqualTo("false");
        }
        assertThat(settings.getProperty("logging.level.org.springframework.ai")).isEqualTo("WARN");
    }
}
