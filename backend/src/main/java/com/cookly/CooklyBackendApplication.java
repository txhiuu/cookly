package com.cookly;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

/**
 * Excludes Spring Boot's default in-memory UserDetailsService (which emits an unused generated
 * dev password) until WP04 introduces database-backed UserDetailsService and JWT authentication.
 */
@SpringBootApplication(exclude = {UserDetailsServiceAutoConfiguration.class})
public class CooklyBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(CooklyBackendApplication.class, args);
	}

}
