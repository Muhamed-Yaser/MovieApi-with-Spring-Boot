package com.netflix.MovieAPI;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class MovieApiApplication {

	public static void main(String[] args) {
		// MCP uses stdout for JSON-RPC; suppress Logback bootstrap status output.
		System.setProperty("logback.statusListenerClass",
				"ch.qos.logback.core.status.NopStatusListener");
		SpringApplication.run(MovieApiApplication.class, args);
	}

}
