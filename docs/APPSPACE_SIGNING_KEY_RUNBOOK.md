# Signing key runbook (pilot login)

Applies to the Causeway-issued pilot tokens (plan `APPSPACE_IDENTITY_TOKEN_IMPLEMENTATION_PLAN.md`, Phase 1, D3).
Login tokens are RS256 JWTs signed with a private RSA key that is never stored in the repository.

## Configuration

| Property (environment variable) | Purpose |
|---|---|
| `indeftly.appspace.auth.signing-jwk` (`INDEFTLY_APPSPACE_SIGNING_JWK`) | Private RSA JWK, JSON, with a `kid`. Signs new tokens. Unset means login and refresh return 503. |
| `indeftly.appspace.auth.issuer` (`INDEFTLY_APPSPACE_ISSUER`) | `iss` written into tokens and checked by the verifier. Required when the signing key is set. The app fails at startup if it is blank. |
| `indeftly.appspace.auth.retired-public-jwks` (`INDEFTLY_APPSPACE_RETIRED_PUBLIC_JWKS`) | Optional JWKS of public keys that are retired but still verify tokens issued before the rotation. |

Secrets come from the environment or the secret store of the host. Never commit a key, and never print one in a log.

When the signing key is set, the verifier trusts the local public keys and does not call `jwk-set-uri`.

## Generate a key

Run this once per key, on a machine you control. Replace `<nimbus.jar>` with `nimbus-jose-jwt` from the Maven cache
(`~/.m2/repository/com/nimbusds/nimbus-jose-jwt/<version>/`) and `<kid>` with a new value such as `sig-2026-12`.

```bash
jshell --class-path <nimbus.jar> --execution local <<'EOF'
System.out.println(new com.nimbusds.jose.jwk.gen.RSAKeyGenerator(2048).keyID("<kid>").generate().toJSONString());
/exit
EOF
```

Store the output in the secret store as `INDEFTLY_APPSPACE_SIGNING_JWK`. Use a new `kid` for every key.

## Check the public keys

After start-up, the public keys are at `GET /api/v1/auth/jwks`. Confirm that the `kid` in the response is the new
one and that no key in it has a `d` field. The response must not contain private material.

## Rotate a key

1. Generate the new key with a new `kid` (above).
2. Move the current public key into `INDEFTLY_APPSPACE_RETIRED_PUBLIC_JWKS`. Take it from `GET /api/v1/auth/jwks` (the
   public JWK for the old `kid`), and wrap it as `{"keys":[ ... ]}`.
3. Set `INDEFTLY_APPSPACE_SIGNING_JWK` to the new private key. Restart the application.
4. Check that a login works and that a token signed with the new `kid` is accepted on an API path.
5. Keep the retired key in `retired-public-jwks` for at least the longest token lifetime (refresh tokens are opaque
   and are not affected by the key; login tokens live 10 minutes). Afterwards remove it and restart.

The retired key must be a public key. The application refuses startup when it holds a private key, when a `kid` is
missing, or when a `kid` is repeated.

## Compromise

If a private key may have leaked:

1. Remove the key from the secret store and generate a new one with a new `kid`.
2. Restart with the new key. Remove the compromised public key from `retired-public-jwks` at once, so it no longer
   verifies tokens.
3. Revoke every refresh token issued before the restart. Run this SQL as the migrator (replace the schema name if it is
   not the default):

   ```sql
   UPDATE appspaces_directory.refresh_token
      SET revoked_at = now()
    WHERE revoked_at IS NULL;
   ```

   All users then log in again.
4. Record the incident and the time of the restart in the audit log of the operator.

## Limits (pilot)

- The login rate limit (plan F4) is kept in memory per process. With more than one instance, each instance counts
  separately until a shared store is added (open item in the plan).
- Refresh tokens live in `appspaces_directory.refresh_token` as SHA-256 hashes only.
