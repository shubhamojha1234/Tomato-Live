package live.tomato;

import io.swagger.v3.oas.annotations.*;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.*;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@OpenAPIDefinition(
    info =
        @Info(
            title = "Tomato Live",
            version = "1.0",
            description =
                "INR amounts. See README for schema examples, actor roles and webhook signing."),
    security = @SecurityRequirement(name = "jwt"))
@SecurityScheme(
    name = "jwt",
    type = SecuritySchemeType.HTTP,
    scheme = "bearer",
    bearerFormat = "JWT")
public class Tomato {
  public static void main(String[] args) {
    SpringApplication.run(Tomato.class, args);
  }
}
