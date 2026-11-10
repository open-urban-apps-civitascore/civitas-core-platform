package de.civitascore.servicegateway.application;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Service gateway. The modules come from the build profile through their auto-configuration; this
 * package scans no module code.
 */
@SpringBootApplication
public class ServiceGatewayApplication {

  /**
   * Starts the gateway.
   *
   * @param args command line arguments
   */
  public static void main(String[] args) {
    SpringApplication.run(ServiceGatewayApplication.class, args);
  }
}
