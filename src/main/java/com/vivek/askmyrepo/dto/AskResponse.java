package com.vivek.askmyrepo.dto;

import java.util.List;

public record AskResponse(String answer, List<Source> sources) {
}