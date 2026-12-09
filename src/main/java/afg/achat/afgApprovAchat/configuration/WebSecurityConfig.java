package afg.achat.afgApprovAchat.configuration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.session.HttpSessionEventPublisher;

import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(securedEnabled = true) 
public class WebSecurityConfig {

    @Autowired
    private MyAuthenticationProvider authProvider;

    @Autowired
    private LoginSuccessHandler loginSuccessHandler;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            // Protection CSRF active (défaut Spring Security) : le jeton est ajouté
            // aux formulaires par Thymeleaf (th:action) et aux appels AJAX par le
            // script du fragment load_script.
            .authorizeHttpRequests(auth -> auth
                    .requestMatchers(
                            "/login",
                            "/login-error",
                            "/error",
                            "/error/**",
                            // Page de maintenance : visible sans être connecté
                            "/maintenance",
                            "/webjars/**",
                            "/img/**",
                            "/static/**",
                            "/select2/**",
                            "/js/**",
                            "/css/**",
                            "/fonts/**",
                            "/assets/**",
                            "/jqueryFiler/**",
                            "/fileUpload/**"
                    ).permitAll()
                .anyRequest().authenticated()

            )
                .exceptionHandling(exception -> exception
                        .accessDeniedPage("/error/403")
                )

                .formLogin(form -> form
                .loginPage("/login")
                .usernameParameter("email")
                .passwordParameter("password")
                .successHandler(loginSuccessHandler)
                .failureUrl("/login-error")
                .permitAll()
            )
            .logout(logout -> logout
                .logoutUrl("/logout")
                .invalidateHttpSession(true)
                .deleteCookies("JSESSIONID")
                .logoutSuccessUrl("/login")
            )
            .sessionManagement(session -> session
                .maximumSessions(1)
                .sessionRegistry(sessionRegistry())
                .expiredUrl("/login?expired")
            )
            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
            );


        return http.build();
    }

    /** Une seule session par utilisateur : une nouvelle connexion ferme la précédente. */
    @Bean
    public SessionRegistry sessionRegistry() {
        return new RegistreSessionsUtilisateur();
    }

    /** Signale au registre les sessions fermées ou expirées, pour qu'il les oublie. */
    @Bean
    public HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    @Bean
    public AuthenticationManager authenticationManager() {
        return new ProviderManager(List.of(authProvider));
    }
}
