package com.utm.registry.hub.api;

public interface HubDeletionGuard {

    boolean hasActiveDronesAtHub(String hubId);
}
