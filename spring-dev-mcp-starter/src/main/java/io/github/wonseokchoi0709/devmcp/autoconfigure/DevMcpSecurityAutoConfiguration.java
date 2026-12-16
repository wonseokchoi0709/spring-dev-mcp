package io.github.wonseokchoi0709.devmcp.autoconfigure;

import io.github.wonseokchoi0709.devmcp.security.LoopbackIpGuard;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

@AutoConfiguration(afterName = {
    "org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration",
    "org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration",
    "org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration"
})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass({SecurityFilterChain.class, HttpSecurity.class})
@ConditionalOnProperty(prefix = "dev.mcp", name = "enabled", havingValue = "true", matchIfMissing = false)
public class DevMcpSecurityAutoConfiguration {

  /**
   * - 호스트 앱에 Spring Security 가 활성화되어 있을 때 /dev-mcp/** 전용 최우선 SecurityFilterChain 을 등록한다.
   * - 호스트 앱의 인증(JWT/세션)에 가로막히지 않으면서도 내부에 LoopbackIpGuard 를 이중 배치해 루프백·Origin 보안을 유지한다.
   * - dev.mcp.security-auto-permit=false 설정 또는 동일 이름 빈 정의로 사용자가 직접 보안 정책을 제어할 수 있다.
   */
  @Bean
  @Order(Ordered.HIGHEST_PRECEDENCE)
  @ConditionalOnBean(HttpSecurity.class)
  @ConditionalOnMissingBean(name = "devMcpSecurityFilterChain")
  @ConditionalOnProperty(prefix = "dev.mcp", name = "security-auto-permit", havingValue = "true", matchIfMissing = true)
  public SecurityFilterChain devMcpSecurityFilterChain(HttpSecurity http) throws Exception {
    return http
        .securityMatcher("/dev-mcp", "/dev-mcp/**")
        .csrf(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .logout(AbstractHttpConfigurer::disable)
        .requestCache(AbstractHttpConfigurer::disable)
        .sessionManagement(session ->
            session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .addFilterBefore(new LoopbackIpGuard(), AnonymousAuthenticationFilter.class)
        .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
        .build();
  }
}
