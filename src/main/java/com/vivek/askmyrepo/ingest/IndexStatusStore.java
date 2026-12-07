package com.vivek.askmyrepo.ingest;

import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

@Component
public class IndexStatusStore {
    private final ConcurrentHashMap<String, IndexStatus> map = new ConcurrentHashMap<>();

    public void set(String key, IndexStatus s) { map.put(key, s); }
    public IndexStatus get(String key) { return map.get(key); }
    public boolean isRunning(String key) {
        IndexStatus s = map.get(key);
        return s != null && (s.state() == IndexState.QUEUED || s.state() == IndexState.INDEXING);
    }
}