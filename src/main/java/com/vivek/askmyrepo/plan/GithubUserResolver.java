package com.vivek.askmyrepo.plan;

import com.vivek.askmyrepo.exception.BadRequestException;
import com.vivek.askmyrepo.exception.NotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.regex.Pattern;

@Service
public class GithubUserResolver {
    private static final Pattern NUMERIC_ID = Pattern.compile("^[0-9]{1,20}$");
    private static final Pattern GITHUB_LOGIN = Pattern.compile("^[A-Za-z0-9](?:[A-Za-z0-9]|-(?=[A-Za-z0-9])){0,38}$");

    private final RestClient http;

    @Autowired
    public GithubUserResolver() {
        this(RestClient.create("https://api.github.com"));
    }

    public GithubUserResolver(RestClient http) {
        this.http = http;
    }

    public ResolvedUser resolve(String userInput) {
        if (userInput == null || userInput.isBlank()) {
            throw new BadRequestException("Enter a GitHub username or numeric user ID.");
        }
        String trimmed = userInput.trim();
        if (trimmed.startsWith("@")) {
            trimmed = trimmed.substring(1).trim();
        }
        if (NUMERIC_ID.matcher(trimmed).matches()) {
            return new ResolvedUser(trimmed, null);
        }
        if (!GITHUB_LOGIN.matcher(trimmed).matches()) {
            throw new BadRequestException("Enter a valid GitHub username or numeric user ID.");
        }

        GithubUserPayload payload;
        try {
            payload = http.get()
                    .uri("/users/{login}", trimmed)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "AskMyRepo")
                    .retrieve()
                    .body(GithubUserPayload.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new NotFoundException("GitHub account '" + trimmed + "' does not exist.");
        } catch (RestClientException e) {
            throw new BadRequestException("Could not verify GitHub account right now. Please try again.");
        }

        if (payload == null || payload.id() == null || payload.login() == null || payload.login().isBlank()) {
            throw new NotFoundException("GitHub account '" + trimmed + "' does not exist.");
        }
        return new ResolvedUser(String.valueOf(payload.id()), payload.login());
    }

    public record ResolvedUser(String userId, String login) {}

    public record GithubUserPayload(Long id, String login) {}
}
