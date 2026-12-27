package live.tomato;

import static live.tomato.Problem.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.time.*;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.*;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
class Security {
  @Bean
  BCryptPasswordEncoder encoder() {
    return new BCryptPasswordEncoder();
  }

  @Bean
  SecretKeySpec key(@Value("${JWT_SECRET}") String secret) {
    if (secret.length() < 32 || secret.startsWith("replace_"))
      throw new IllegalArgumentException("Set a strong JWT_SECRET");
    return new SecretKeySpec(
        secret.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256");
  }

  @Bean
  JwtEncoder jwtEncoder(SecretKeySpec key) {
    return new NimbusJwtEncoder(new ImmutableSecret<>(key));
  }

  @Bean
  JwtDecoder decoder(SecretKeySpec key, Db db) {
    var decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<Jwt>(
            JwtValidators.createDefaultWithIssuer("tomato"),
            jwt ->
                db.count(
                            "select count(*) from users where id=? and version=? and role=?",
                            jwt.getSubject(),
                            jwt.getClaim("ver"),
                            jwt.getClaimAsString("role"))
                        == 1
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
    return decoder;
  }

  static Jwt jwt() {
    return (Jwt) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
  }

  static String me() {
    return jwt().getSubject();
  }

  static String role() {
    return jwt().getClaimAsString("role");
  }

  static void allow(String... roles) {
    require(Arrays.asList(roles).contains(role()), 403, "Role not permitted");
  }

  static void rider(String id) {
    allow("RIDER");
    require(id.equals(me()), 403, "Different rider");
  }

  static void fail(HttpServletResponse res, int code, String message) throws IOException {
    res.setStatus(code);
    res.setContentType("application/json");
    new ObjectMapper().writeValue(res.getOutputStream(), error(code, message));
  }

  @Bean
  SecurityFilterChain chain(
      HttpSecurity http,
      StringRedisTemplate redis,
      @Value("${FRONTEND_URL:http://localhost:3000}") String url,
      @Value("${RATE_LIMIT:600}") int limit)
      throws Exception {
    CorsConfiguration c = new CorsConfiguration();
    c.setAllowedOrigins(List.of(url));
    c.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
    c.setAllowedHeaders(
        List.of("Content-Type", "Authorization", "Idempotency-Key", "Last-Event-ID"));
    return http.csrf(x -> x.disable())
        .cors(x -> x.configurationSource(req -> c))
        .sessionManagement(x -> x.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            x ->
                x.dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers(org.springframework.http.HttpMethod.GET, "/")
                    .permitAll()
                    .requestMatchers(org.springframework.http.HttpMethod.HEAD, "/")
                    .permitAll()
                    .requestMatchers(
                        "/api/config",
                        "/api/auth/register",
                        "/api/auth/login",
                        "/api/auth/demo",
                        "/api/eval/actors",
                        "/api/payments/webhook",
                        "/api/payments/stripe/webhook",
                        "/docs",
                        "/swagger-ui/**",
                        "/v3/api-docs/**",
                        "/actuator/health")
                    .permitAll()
                    .requestMatchers(
                        org.springframework.http.HttpMethod.GET,
                        "/api/discover",
                        "/api/collections",
                        "/api/restaurants",
                        "/api/restaurants/*")
                    .permitAll()
                    .requestMatchers("/actuator/**")
                    .hasAuthority("SCOPE_admin")
                    .anyRequest()
                    .authenticated())
        .oauth2ResourceServer(
            x ->
                x.jwt(j -> {})
                    .authenticationEntryPoint(
                        (req, res, e) -> fail(res, 401, "Invalid or expired token")))
        .exceptionHandling(
            x ->
                x.authenticationEntryPoint(
                        (req, res, e) -> fail(res, 401, "Authentication required"))
                    .accessDeniedHandler((req, res, e) -> fail(res, 403, "Forbidden")))
        .addFilterAfter(
            new OncePerRequestFilter() {
              protected void doFilterInternal(
                  HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                  throws ServletException, IOException {
                if (req.getRequestURI().startsWith("/api/")) {
                  var auth = SecurityContextHolder.getContext().getAuthentication();
                  String bucket =
                      "limit:"
                          + (auth == null ? req.getRemoteAddr() : auth.getName())
                          + ":"
                          + req.getRequestURI().split("/", -1)[2]
                          + ":"
                          + Instant.now().getEpochSecond() / 60;
                  long n = redis.opsForValue().increment(bucket);
                  if (n == 1) redis.expire(bucket, Duration.ofMinutes(2));
                  int max =
                      switch (req.getRequestURI()) {
                        case "/api/auth/login", "/api/auth/register" -> Math.min(limit, 45);
                        case "/api/eval/actors" -> Math.min(limit, 60);
                        default -> limit;
                      };
                  if (n > max) {
                    fail(res, 429, "Too many requests");
                    return;
                  }
                }
                chain.doFilter(req, res);
              }
            },
            BearerTokenAuthenticationFilter.class)
        .build();
  }
}
