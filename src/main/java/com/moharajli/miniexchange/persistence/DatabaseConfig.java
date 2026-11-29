package com.moharajli.miniexchange.persistence;

import com.moharajli.miniexchange.common.Validation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public record DatabaseConfig(String url, String user, String password) {

    private static final String URL = "DB_URL";
    private static final String USER = "DB_USER";
    private static final String PASSWORD = "DB_PASSWORD";

    public DatabaseConfig {
        Validation.requireNotNull(url, "Database url");
        Validation.requireNotNull(user, "Database user");
        Validation.requireNotNull(password, "Database password");
    }

    public static DatabaseConfig fromEnvironment(Map<String, String> env) {
        List<String> missing = new ArrayList<>();
        for (String name : List.of(URL, USER, PASSWORD)) {
            String value = env.get(name);
            if (value == null || value.isBlank()) {
                missing.add(name);
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Missing environment variables: " + String.join(", ", missing));
        }
        return new DatabaseConfig(env.get(URL), env.get(USER), env.get(PASSWORD));
    }

    @Override
    public String toString() {
        return "DatabaseConfig[url=" + url + ", user=" + user + ", password=****]";
    }
}
