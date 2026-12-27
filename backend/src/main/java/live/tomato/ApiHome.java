package live.tomato;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Hidden
@RestController
class ApiHome {
  @GetMapping(value = "/", produces = MediaType.TEXT_HTML_VALUE)
  String home() {
    return """
        <!doctype html>
        <html lang="en">
          <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>Tomato Live API</title>
          </head>
          <body>
            <main>
              <h1>Tomato Live API</h1>
              <p>Order dispatch, rider tracking and order support</p>
              <ul>
                <li><a href="/docs">Explore the API in Swagger UI</a></li>
                <li><a href="/v3/api-docs">OpenAPI JSON</a></li>
                <li><a href="/actuator/health">Service health</a></li>
                <li><a href="https://tomato-live-web-sjqt.onrender.com/">Customer storefront</a></li>
              </ul>
            </main>
          </body>
        </html>
        """;
  }
}
