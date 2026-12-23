package com.ultikits.plugins.mail.config;

import com.ultikits.ultitools.annotations.Bean;
import com.ultikits.ultitools.annotations.Configuration;

import java.time.Clock;

/**
 * Publishes the module's wall clock as a container bean so tests can replace it with
 * {@code BeanOverrides}.
 */
@Configuration
public class MailTimeConfiguration {

    @Bean
    public Clock mailClock() {
        return Clock.systemUTC();
    }
}
