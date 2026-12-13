package com.paylink.paylink.common.security;

import java.util.Optional;

/**
 * Shared contract exposing the authenticated actor to domain services without coupling to HTTP or JWT internals.
 */
public interface CurrentActorProvider {

	Optional<AuthenticatedActor> getCurrentActor();

	AuthenticatedActor requireCurrentActor();
}
