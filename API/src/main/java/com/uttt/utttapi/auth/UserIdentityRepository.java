package com.uttt.utttapi.auth;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UserIdentityRepository extends JpaRepository<UserIdentityEntity, Long> {

    Optional<UserIdentityEntity> findByProviderAndProviderSubject(String provider, String providerSubject);
}
