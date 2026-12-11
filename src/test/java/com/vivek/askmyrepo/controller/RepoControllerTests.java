package com.vivek.askmyrepo.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vivek.askmyrepo.config.JacksonConfig;
import com.vivek.askmyrepo.config.SecurityConfig;
import com.vivek.askmyrepo.dto.AskResponse;
import com.vivek.askmyrepo.dto.LimitProperties;
import com.vivek.askmyrepo.dto.Source;
import com.vivek.askmyrepo.entity.ChatMessage;
import com.vivek.askmyrepo.entity.IndexedRepo;
import com.vivek.askmyrepo.exception.ApiExceptionHandler;
import com.vivek.askmyrepo.exception.NotFoundException;
import com.vivek.askmyrepo.ingest.IndexState;
import com.vivek.askmyrepo.ingest.IndexStatus;
import com.vivek.askmyrepo.ingest.IndexStatusStore;
import com.vivek.askmyrepo.ingest.RepoRef;
import com.vivek.askmyrepo.plan.Plan;
import com.vivek.askmyrepo.plan.PlanLimits;
import com.vivek.askmyrepo.plan.PlanService;
import com.vivek.askmyrepo.repository.ChatMessageRepository;
import com.vivek.askmyrepo.repository.IndexedRepoRepository;
import com.vivek.askmyrepo.service.AskService;
import com.vivek.askmyrepo.service.IndexService;
import com.vivek.askmyrepo.service.RepoDeleteService;
import com.vivek.askmyrepo.service.UsageLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RepoController.class)
@Import({SecurityConfig.class, ApiExceptionHandler.class, JacksonConfig.class, RepoControllerTests.TestConfig.class})
@TestPropertySource(properties = {
        "app.frontend-url=http://localhost:5173",
        "spring.app.cors.allowed-origins=http://localhost:3000",
        "askmyrepo.ingest.max-files=300",
        "askmyrepo.ingest.max-file-bytes=100000",
        "askmyrepo.ingest.max-total-bytes=3000000",
        "askmyrepo.limits.asks-per-user=2",
        "askmyrepo.limits.indexes-per-user=5",
        "askmyrepo.limits.asks-global=100",
        "askmyrepo.limits.indexes-global=50",
        "askmyrepo.limits.admin-ids=999"
})
class RepoControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private IndexService indexService;

    @MockitoBean
    private RepoDeleteService repoDeleteService;

    @MockitoBean
    private AskService askService;

    @MockitoBean
    private IndexStatusStore statusStore;

    @MockitoBean
    private UsageLimiter limiter;

    @MockitoBean
    private PlanService planService;

    @MockitoBean
    private IndexedRepoRepository indexedRepoRepository;

    @MockitoBean
    private ChatMessageRepository chatMessageRepository;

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
            return new LimitProperties(2, 5, 100, 50, List.of("999"));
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
    void pingWorksWithoutAuth() throws Exception {
        mockMvc.perform(get("/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void unauthenticatedApiCallsReturn401JsonInsteadOfRedirect() throws Exception {
        mockMvc.perform(get("/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").value("Please sign in with GitHub to continue."));

        mockMvc.perform(get("/repos"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Please sign in with GitHub to continue."));

        mockMvc.perform(post("/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repoUrl\":\"https://github.com/octocat/Spoon-Knife\",\"question\":\"hi\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Please sign in with GitHub to continue."));
    }

    @Test
    void logoutReturnsNoContentWithoutRedirect() throws Exception {
        MockHttpSession session = authenticatedSession(42L, "octocat");
        mockMvc.perform(post("/logout").session(session))
                .andExpect(status().isNoContent());
    }

    @Test
    void corsAllowsFrontendOriginWithCredentials() throws Exception {
        mockMvc.perform(options("/me")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test
    void meReturnsUserAndNonNegativeQuotas() throws Exception {
        MockHttpSession session = authenticatedSession(42L, "octocat");
        when(planService.effectivePlan("42")).thenReturn(Plan.FREE);
        when(planService.limitsFor(Plan.FREE)).thenReturn(new PlanLimits(15, 5));
        when(planService.proPriceInr()).thenReturn(100);
        when(planService.defaultProDays()).thenReturn(30);
        when(planService.freeAsksPerDay()).thenReturn(15);
        when(planService.freeIndexesPerDay()).thenReturn(5);
        when(planService.proAsksPerDay()).thenReturn(50);
        when(planService.proIndexesPerDay()).thenReturn(10);
        when(limiter.used("ask", "42")).thenReturn(20);
        when(limiter.used("index", "42")).thenReturn(1);

        mockMvc.perform(get("/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.login").value("octocat"))
                .andExpect(jsonPath("$.avatar").value("https://avatars.githubusercontent.com/u/42"))
                .andExpect(jsonPath("$.plan").value("FREE"))
                .andExpect(jsonPath("$.planExpiresAt").doesNotExist())
                .andExpect(jsonPath("$.asksLimit").value(15))
                .andExpect(jsonPath("$.indexesLimit").value(5))
                .andExpect(jsonPath("$.asksLeft").value(0))
                .andExpect(jsonPath("$.indexesLeft").value(4))
                .andExpect(jsonPath("$.unlimited").value(false))
                .andExpect(jsonPath("$.proPriceInr").value(100));
    }

    @Test
    void meReturnsProPlanAndExpiryForProUser() throws Exception {
        MockHttpSession session = authenticatedSession(77L, "prodev");
        java.time.Instant expiry = java.time.Instant.parse("2027-01-10T00:00:00Z");
        when(planService.effectivePlan("77")).thenReturn(Plan.PRO);
        when(planService.limitsFor(Plan.PRO)).thenReturn(new PlanLimits(50, 10));
        when(planService.activeProExpiry("77")).thenReturn(Optional.of(expiry));
        when(planService.proPriceInr()).thenReturn(100);
        when(planService.defaultProDays()).thenReturn(30);
        when(planService.freeAsksPerDay()).thenReturn(15);
        when(planService.freeIndexesPerDay()).thenReturn(5);
        when(planService.proAsksPerDay()).thenReturn(50);
        when(planService.proIndexesPerDay()).thenReturn(10);
        when(limiter.used("ask", "77")).thenReturn(12);
        when(limiter.used("index", "77")).thenReturn(2);

        mockMvc.perform(get("/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("PRO"))
                .andExpect(jsonPath("$.planExpiresAt").value("2027-01-10T00:00:00Z"))
                .andExpect(jsonPath("$.unlimited").value(false))
                .andExpect(jsonPath("$.asksLimit").value(50))
                .andExpect(jsonPath("$.indexesLimit").value(10))
                .andExpect(jsonPath("$.asksLeft").value(38))
                .andExpect(jsonPath("$.indexesLeft").value(8));
    }

    @Test
    void meReturnsUnlimitedAndMinusOneForAdmins() throws Exception {
        MockHttpSession session = authenticatedSession(999L, "admin");
        when(planService.effectivePlan("999")).thenReturn(Plan.ADMIN);
        when(planService.limitsFor(Plan.ADMIN)).thenReturn(new PlanLimits(-1, -1));
        when(planService.proPriceInr()).thenReturn(100);
        when(planService.defaultProDays()).thenReturn(30);
        when(planService.freeAsksPerDay()).thenReturn(15);
        when(planService.freeIndexesPerDay()).thenReturn(5);
        when(planService.proAsksPerDay()).thenReturn(50);
        when(planService.proIndexesPerDay()).thenReturn(10);

        mockMvc.perform(get("/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(999))
                .andExpect(jsonPath("$.login").value("admin"))
                .andExpect(jsonPath("$.avatar").value("https://avatars.githubusercontent.com/u/999"))
                .andExpect(jsonPath("$.plan").value("ADMIN"))
                .andExpect(jsonPath("$.asksLimit").value(-1))
                .andExpect(jsonPath("$.indexesLimit").value(-1))
                .andExpect(jsonPath("$.asksLeft").value(-1))
                .andExpect(jsonPath("$.indexesLeft").value(-1))
                .andExpect(jsonPath("$.unlimited").value(true));
    }

    @Test
    void listReposSerializesUpdatedAtAsIsoString() throws Exception {
        MockHttpSession session = authenticatedSession(42L, "octocat");
        IndexedRepo repo = new IndexedRepo("42", "octocat/Spoon-Knife", "https://github.com/octocat/Spoon-Knife", "READY", 12);
        when(indexedRepoRepository.findByUserIdOrderByUpdatedAtDesc("42")).thenReturn(List.of(repo));

        mockMvc.perform(get("/repos").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value("42"))
                .andExpect(jsonPath("$[0].repoKey").value("octocat/Spoon-Knife"))
                .andExpect(jsonPath("$[0].repoUrl").value("https://github.com/octocat/Spoon-Knife"))
                .andExpect(jsonPath("$[0].status").value("READY"))
                .andExpect(jsonPath("$[0].chunkCount").value(12))
                .andExpect(jsonPath("$[0].updatedAt").isString());
    }

    @Test
    void indexSavesCanonicalUrlSynchronouslyAndStartsAsyncJob() throws Exception {
        MockHttpSession session = authenticatedSession(42L, "octocat");
        when(statusStore.isRunning("octocat/Spoon-Knife")).thenReturn(false);
        when(statusStore.tryStart("octocat/Spoon-Knife")).thenReturn(true);
        when(statusStore.get("octocat/Spoon-Knife"))
                .thenReturn(new IndexStatus(IndexState.QUEUED, 0, 0, "Queued"));

        mockMvc.perform(post("/repos/index").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repoUrl\":\"https://github.com/octocat/Spoon-Knife.git/\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.state").value("QUEUED"))
                .andExpect(jsonPath("$.message").value("Queued"));

        verify(indexService).saveOrUpdateRepo("42", "octocat/Spoon-Knife", "https://github.com/octocat/Spoon-Knife", "QUEUED", 0);
        verify(indexService).indexAsync(eq("42"), eq("https://github.com/octocat/Spoon-Knife"), eq(new RepoRef("octocat", "Spoon-Knife")));
    }

    @Test
    void statusFallsBackToFailedWhenDbSaysIndexingWithoutActiveJob() throws Exception {
        MockHttpSession session = authenticatedSession(42L, "octocat");
        when(statusStore.get("octocat/Spoon-Knife")).thenReturn(null);
        when(indexedRepoRepository.findByUserIdAndRepoKey("42", "octocat/Spoon-Knife"))
                .thenReturn(Optional.of(new IndexedRepo("42", "octocat/Spoon-Knife", "https://github.com/octocat/Spoon-Knife", "INDEXING", 0)));

        mockMvc.perform(get("/repos/status")
                        .param("repoUrl", "https://github.com/octocat/Spoon-Knife")
                        .session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("FAILED"))
                .andExpect(jsonPath("$.message").value("Live status is unavailable. Index again to restart."));
    }

    @Test
    void askRejectsUnindexedRepoWithoutConsumingQuota() throws Exception {
        MockHttpSession session = authenticatedSession(42L, "octocat");
        when(statusStore.get("octocat/Spoon-Knife")).thenReturn(null);
        when(indexedRepoRepository.findByUserIdAndRepoKey("42", "octocat/Spoon-Knife"))
                .thenReturn(Optional.empty());

        mockMvc.perform(post("/ask").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repoUrl\":\"https://github.com/octocat/Spoon-Knife\",\"question\":\"How does it work?\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Please index this repository before asking questions."));

        verify(limiter, never()).check(any(), any(), anyInt(), anyInt());
    }

    @Test
    void askReturnsAnswerAndSourcesAndRefundsOnFailure() throws Exception {
        MockHttpSession session = authenticatedSession(42L, "octocat");
        when(statusStore.get("octocat/Spoon-Knife"))
                .thenReturn(new IndexStatus(IndexState.READY, 10, 10, "Ready"));
        when(askService.ask("42", "octocat", "Spoon-Knife", "What is index.html?"))
                .thenReturn(new AskResponse("It renders a heading.", List.of(new Source("index.html", 1, 20))));

        mockMvc.perform(post("/ask").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repoUrl\":\"https://github.com/octocat/Spoon-Knife\",\"question\":\"  What is index.html?  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("It renders a heading."))
                .andExpect(jsonPath("$.sources[0].path").value("index.html"))
                .andExpect(jsonPath("$.sources[0].startLine").value(1))
                .andExpect(jsonPath("$.sources[0].endLine").value(20));

        when(askService.ask("42", "octocat", "Spoon-Knife", "Trigger error"))
                .thenThrow(new RuntimeException("AI overload"));

        mockMvc.perform(post("/ask").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repoUrl\":\"https://github.com/octocat/Spoon-Knife\",\"question\":\"Trigger error\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("Something went wrong. Please try again."));

        verify(limiter).refund("ask", "42");
    }

    @Test
    void messagesReturnsParsedSourcesAndCreatedAt() throws Exception {
        MockHttpSession session = authenticatedSession(42L, "octocat");
        ChatMessage msg = new ChatMessage(
                "42",
                "octocat/Spoon-Knife",
                "Where is README?",
                "At the root.",
                "[{\"path\":\"README.md\",\"startLine\":1,\"endLine\":10}]"
        );
        when(chatMessageRepository.findByUserIdAndRepoKeyOrderByCreatedAtAsc("42", "octocat/Spoon-Knife"))
                .thenReturn(List.of(msg));

        mockMvc.perform(get("/repos/messages")
                        .param("repoUrl", "https://github.com/octocat/Spoon-Knife")
                        .session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].question").value("Where is README?"))
                .andExpect(jsonPath("$[0].answer").value("At the root."))
                .andExpect(jsonPath("$[0].sources[0].path").value("README.md"))
                .andExpect(jsonPath("$[0].sources[0].startLine").value(1))
                .andExpect(jsonPath("$[0].sources[0].endLine").value(10))
                .andExpect(jsonPath("$[0].createdAt").isString());
    }

    @Test
    void indexJoiningRunningJobSavesRepoForJoiningUserAndReturns200() throws Exception {
        MockHttpSession session = authenticatedSession(77L, "joiner");
        when(statusStore.isRunning("octocat/Spoon-Knife")).thenReturn(true);
        when(statusStore.get("octocat/Spoon-Knife"))
                .thenReturn(new IndexStatus(IndexState.INDEXING, 20, 60, "Embedding code"));

        mockMvc.perform(post("/repos/index").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repoUrl\":\"https://github.com/octocat/Spoon-Knife\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("INDEXING"))
                .andExpect(jsonPath("$.done").value(20))
                .andExpect(jsonPath("$.total").value(60));

        verify(indexService).saveOrUpdateRepo("77", "octocat/Spoon-Knife", "https://github.com/octocat/Spoon-Knife", "INDEXING", 20);
        verify(limiter, never()).check(any(), any(), anyInt(), anyInt());
    }

    @Test
    void statusReturnsDbFallbackReadyOr404WhenNotIndexed() throws Exception {
        MockHttpSession session = authenticatedSession(42L, "octocat");
        when(statusStore.get("octocat/Spoon-Knife")).thenReturn(null);
        when(indexedRepoRepository.findByUserIdAndRepoKey("42", "octocat/Spoon-Knife"))
                .thenReturn(Optional.of(new IndexedRepo("42", "octocat/Spoon-Knife", "https://github.com/octocat/Spoon-Knife", "READY", 15)));

        mockMvc.perform(get("/repos/status")
                        .param("repoUrl", "https://github.com/octocat/Spoon-Knife")
                        .session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("READY"))
                .andExpect(jsonPath("$.done").value(15))
                .andExpect(jsonPath("$.total").value(15))
                .andExpect(jsonPath("$.message").value("Saved index is ready."));

        when(statusStore.get("octocat/Hello-World")).thenReturn(null);
        when(indexedRepoRepository.findByUserIdAndRepoKey("42", "octocat/Hello-World"))
                .thenReturn(Optional.empty());

        mockMvc.perform(get("/repos/status")
                        .param("repoUrl", "https://github.com/octocat/Hello-World")
                        .session(session))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("This repo has not been indexed yet."));
    }

    @Test
    void malformedJsonAndMissingParamReturn400Json() throws Exception {
        MockHttpSession session = authenticatedSession(42L, "octocat");

        mockMvc.perform(post("/ask").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid request payload."));

        mockMvc.perform(get("/repos/status").session(session))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Missing required parameter: repoUrl"));
    }

    @Test
    void deleteRepoRequiresAuthAndDeletesOwnedRepo() throws Exception {
        mockMvc.perform(delete("/repos").param("repoUrl", "https://github.com/octocat/Spoon-Knife"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Please sign in with GitHub to continue."));

        MockHttpSession session = authenticatedSession(42L, "octocat");
        RepoRef ref = new RepoRef("octocat", "Spoon-Knife");
        doNothing().when(repoDeleteService).deleteRepo("42", ref);

        mockMvc.perform(delete("/repos")
                        .param("repoUrl", "https://github.com/octocat/Spoon-Knife")
                        .session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted").value(true))
                .andExpect(jsonPath("$.repoKey").value("octocat/Spoon-Knife"))
                .andExpect(jsonPath("$.repoUrl").value("https://github.com/octocat/Spoon-Knife"));

        verify(repoDeleteService).deleteRepo("42", ref);

        mockMvc.perform(delete("/repos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repoUrl\":\"https://github.com/octocat/Spoon-Knife\"}")
                        .session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted").value(true));

        doThrow(new NotFoundException("Repository not found."))
                .when(repoDeleteService).deleteRepo("42", new RepoRef("octocat", "Private-Repo"));

        mockMvc.perform(delete("/repos")
                        .param("repoUrl", "https://github.com/octocat/Private-Repo")
                        .session(session))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Repository not found."));
    }

    @Test
    void unsupportedHttpMethodReturns405JsonInsteadOf500() throws Exception {
        MockHttpSession session = authenticatedSession(42L, "octocat");

        mockMvc.perform(put("/repos").session(session))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").isString());
    }
}
