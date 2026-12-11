package com.vivek.askmyrepo.controller;

import com.vivek.askmyrepo.config.JacksonConfig;
import com.vivek.askmyrepo.config.SecurityConfig;
import com.vivek.askmyrepo.dto.LimitProperties;
import com.vivek.askmyrepo.exception.ApiExceptionHandler;
import com.vivek.askmyrepo.exception.NotFoundException;
import com.vivek.askmyrepo.plan.GithubUserResolver;
import com.vivek.askmyrepo.plan.PlanService;
import com.vivek.askmyrepo.service.UsageLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminPlanController.class)
@Import({SecurityConfig.class, ApiExceptionHandler.class, JacksonConfig.class, AdminPlanControllerTests.TestConfig.class})
@TestPropertySource(properties = {
        "app.frontend-url=http://localhost:5173",
        "askmyrepo.limits.asks-per-user=15",
        "askmyrepo.limits.indexes-per-user=5",
        "askmyrepo.limits.asks-global=100",
        "askmyrepo.limits.indexes-global=50",
        "askmyrepo.limits.admin-ids=999"
})
class AdminPlanControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UsageLimiter limiter;

    @MockitoBean
    private PlanService planService;

    @MockitoBean
    private GithubUserResolver githubUserResolver;

    @EnableWebSecurity
    static class TestConfig {
        @Bean
        ClientRegistrationRepository clientRegistrationRepository() {
            ClientRegistration reg = ClientRegistration.withRegistrationId("github")
                    .clientId("test-id")
                    .clientSecret("test-secret")
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                    .authorizationUri("https://github.com/login/oauth/authorize")
                    .tokenUri("https://github.com/login/oauth/access_token")
                    .userInfoUri("https://api.github.com/user")
                    .userNameAttributeName("id")
                    .build();
            return new InMemoryClientRegistrationRepository(reg);
        }

        @Bean
        LimitProperties limitProperties() {
            return new LimitProperties(15, 5, 100, 50, List.of("999"));
        }
    }

    private MockHttpSession authenticatedSession(long id, String login) {
        OAuth2User principal = new DefaultOAuth2User(
                List.of(new SimpleGrantedAuthority("ROLE_USER")),
                Map.of(
                        "id", id,
                        "login", login,
                        "avatar_url", "https://avatars.githubusercontent.com/u/" + id
                ),
                "id"
        );
        OAuth2AuthenticationToken auth = new OAuth2AuthenticationToken(
                principal, principal.getAuthorities(), "github");
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(auth));
        return session;
    }

    @Test
    void unauthenticatedRequestsReturn401() throws Exception {
        mockMvc.perform(get("/admin/plans"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Please sign in with GitHub to continue."));

        mockMvc.perform(post("/admin/plans/grant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user\":\"octocat\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/admin/plans/revoke")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user\":\"octocat\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void nonAdminRequestsReturn403() throws Exception {
        MockHttpSession session = authenticatedSession(42L, "octocat");
        when(limiter.isAdmin("42")).thenReturn(false);

        mockMvc.perform(get("/admin/plans").session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Admin access required."));

        mockMvc.perform(post("/admin/plans/grant").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user\":\"octocat\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Admin access required."));

        mockMvc.perform(post("/admin/plans/revoke").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user\":\"octocat\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Admin access required."));

        verifyNoInteractions(planService, githubUserResolver);
    }

    @Test
    void adminCanListGrantAndRevokePlans() throws Exception {
        MockHttpSession session = authenticatedSession(999L, "admin");
        when(limiter.isAdmin("999")).thenReturn(true);

        PlanService.ActiveProUser active = new PlanService.ActiveProUser(
                "42", "octocat", "2026-12-11T00:00:00Z", "2027-01-10T00:00:00Z", 30);
        PlanService.PlanGrantLogEntry log = new PlanService.PlanGrantLogEntry(
                1L, "42", "octocat", "PRO", 30, "GRANT", "999", "manual", "UPI", "2026-12-11T00:00:00Z");

        when(planService.listActiveProUsers()).thenReturn(List.of(active));
        when(planService.recentLogs(20)).thenReturn(List.of(log));

        mockMvc.perform(get("/admin/plans").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeProUsers[0].userId").value("42"))
                .andExpect(jsonPath("$.activeProUsers[0].login").value("octocat"))
                .andExpect(jsonPath("$.activeProUsers[0].daysLeft").value(30))
                .andExpect(jsonPath("$.recentLogs[0].action").value("GRANT"));

        when(githubUserResolver.resolve("octocat"))
                .thenReturn(new GithubUserResolver.ResolvedUser("42", "octocat"));
        when(planService.grantPro("42", "octocat", 30, "999", "manual", "UPI"))
                .thenReturn(active);

        mockMvc.perform(post("/admin/plans/grant").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user\":\"octocat\",\"days\":30,\"note\":\"UPI\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("42"))
                .andExpect(jsonPath("$.login").value("octocat"));

        verify(planService).grantPro("42", "octocat", 30, "999", "manual", "UPI");

        when(planService.revoke("42", "999", "done"))
                .thenReturn(new PlanService.RevokeResult(true, "42", "octocat"));

        mockMvc.perform(post("/admin/plans/revoke").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user\":\"octocat\",\"note\":\"done\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revoked").value(true))
                .andExpect(jsonPath("$.userId").value("42"));

        when(githubUserResolver.resolve("missing-user-xyz"))
                .thenThrow(new NotFoundException("GitHub account 'missing-user-xyz' does not exist."));

        mockMvc.perform(post("/admin/plans/grant").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user\":\"missing-user-xyz\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("GitHub account 'missing-user-xyz' does not exist."));
    }
}
