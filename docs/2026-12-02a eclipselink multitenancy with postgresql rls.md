

Google: eclipselink multitenancy with postgresql rls


~~**To combine EclipseLink with PostgreSQL Row-Level Security (RLS), use a `SessionEventAdapter` to inject a transaction-scoped tenant ID (`set\_config`) whenever EclipseLink acquires a database connection, and pair it with EclipseLink's `@Multitenant` annotations for defense-in-depth.**

~~**While PostgreSQL RLS enforces isolation directly at the database engine level, EclipseLink manages connection pooling and L2 caching in the application layer. Both layers need to stay synchronized to avoid data leaks or stale reads.**


~~**1. PostgreSQL Setup (Database Layer)**

~~**Create a non-superuser application role (table owners and superusers bypass RLS by default) and apply a strict RLS policy to your tenant tables. \[[1](https://www.google.com/goto?url=CAEShwEBxCJF1-wv4DObvAQJWFJxjv6CmDHtYvAIEUHu1TRSZq-bLTauon7rMQ9O3qKBOw0Gq2ITjsmGxbmamfamgprx1a3M79XkdP44hYwbcE2zK6HEJYQNcNAFdee4lbOQZqRViQ_Wl9xfu4wL5QAwYsDBEasY1s1KGAfWmwETuFnJ06dEl39Vtm0), [2](https://www.google.com/goto?url=CAESdQHEIkXX_tcMlYV9V4CmPWzjCp12Dwy4MIVVYkdAEThUImFiiRo_umBlLy21xGJfqwUahR8UqSbgP9WhZxgFy5jaTHbOGKSNOA1OvEuEKnTFd28nKMpWv7-LQe6XwxVCC_gYX3a-ATqQN9SOSOYdFxaEGjvr2w)\]**

~~**sql**

```
~~**`-- 1. Enable and force RLS so even the table owner is restricted`**

~~**`ALTER TABLE orders ENABLE ROW LEVEL SECURITY;`**

~~**`ALTER TABLE orders FORCE ROW LEVEL SECURITY;`**


~~**`-- 2. Create a fail-closed policy using a custom session variable`**

~~**`-- NULLIF ensures an empty/unset variable evaluates to NULL (returning 0 rows) rather than throwing a cast error`**

~~**`CREATE POLICY tenant\_isolation\_policy ON orders`**

~~`    **FOR ALL`**

~~`    **USING (tenant\_id = NULLIF(current\_setting('app.current\_tenant', true), '')::uuid)`**

~~`    **WITH CHECK (tenant\_id = NULLIF(current\_setting('app.current\_tenant', true), '')::uuid);`**
```

~~**Use code with caution.**

- ~~**Composite Indexes. Prefix your indexes with `tenant\_id` (e.g., `(tenant\_id, created\_at)`) so PostgreSQL does not perform full table scans when evaluating the RLS predicate. \[[1](https://www.google.com/goto?url=CAESiwEBxCJF1-UpaEhf5ygmcgpe5ru5zrxlMUaXj7lTUxifqKUou2O9qzfpakjUUosAYYf8sDwAUD-FJE0Z6IYpDYAcr_0eWjn5U7q9_s-R7kFdNFyJmCDR9DrCx65yfjuaHtIon3WdQZUU0gUZ_CqL2Mj9FCXjDEhdSPbeOJb2oWBf3FC1GjLe_vsqWEV2)\]**

- ~~**Unique Constraints. PostgreSQL unique and primary key checks ignore RLS. Include `tenant\_id` in unique constraints so one tenant cannot infer another tenant's data via duplicate key errors. \[[1](https://www.google.com/goto?url=CAESwAEBxCJF1yc1Ht2o334hIIjYNZTPjE_XNazfE5XRsjyh7ldDdOjQjsRXfTAtFusrAqM8zos0skVj7_QpuDfdnVMtXiFqsAA1s8Yqb9hR8kzidn1kWf_zs7X_Ral3b19GLgKhvj4VX1JQ9YKQQA_sHCUdkGsiQrd5Hq5PG2BznjgmX6JWjpk3_TrjAx8b7m56neHp57gfpKsR-IAic-WxwgN3aKHwmoRSJpHD6xmpeUthaJOnbP-twYzkGxLdzIxxI9Q)\]**


~~**2. EclipseLink Connection Hook (Session Layer)**

~~**Because pooled connections are reused across different tenant requests, you must set the tenant context on the connection right after acquisition and ensure it resets when the transaction ends. \[[1](https://www.google.com/goto?url=CAESpQEBxCJF14OQ-p8RCZO4FlSRK142dLfNRjLIBlItpk_LZoy1WjLiwhfp6lvQSSchRCoUZLk0iuj2VlLzALcMUkjpKeH3kLvWOh-nAtLS5Foc466_PQQNrSRcD_v0DalQBpJlkjVQmLbhYuEm05cNM-WV_LzaNI7r8fzU7OgX991let5iFc-tw75V44524-mKvZmKZCoqsF1QhZCp2OPQ34JzJaEAElY), [2](https://www.google.com/goto?url=CAESwwEBxCJF10LrWnU26yxQK12bvKbXnNqqYYv_cJ-D4G_wD89olLeZDkFLgApVjk_Oo6bcajtL4kszCOXACrwiKem1F0RzcORok_rE1n6cLl3byUs6pVau6XshEtsASMLqKaWj40kgNeEjti61cJMo11ipfhPjQxxtGnHR00KJX7AxYo46zulCUMD_XhrC9zFDLOsQm9VKfIBIcCoioKbEEkMGikzvUqUHFNHFv49uOy0G9ppbnSNtdp1wOBN5AnxwzbLbPsY)\]**

~~**Extend [SessionEventAdapter](https://www.google.com/url?sa=i&source=web&url=CAESmQEBxCJF19Rb1kjZRaU_h4qlRKjUErNSAQEiNUwfSNkVZv9I6P7IrqtMLeNFKq5s2FDiqdsVuQZYX48GQtGFYShM4IqqCvwu-n3Ifc_TF7lJdFpGrK9Ew9jynNsgNbYSZjTbBMwqBEyRMlpZNwTPe4TIC9My7rAVhlHeJ9QNP4LoeVd-VYN40a3k7DuhHtJPsKs04QGB4VdJ-L0&uoh=2&ved=2ahUKEwiU1Kr3tLSYAxXe5MkDHVsdGSYQy_kOegoIAggACAAIJBAC&opi=89978449&cd&psig=AOvVaw3SXWe0ZzQTc73cbzknM-xY&ust=1796290291829000) and override `postAcquireConnection` (or `postBeginTransaction` if you use a connection pooler like PgBouncer in transaction mode): \[[1](https://www.google.com/goto?url=CAESmQEBxCJF19Rb1kjZRaU_h4qlRKjUErNSAQEiNUwfSNkVZv9I6P7IrqtMLeNFKq5s2FDiqdsVuQZYX48GQtGFYShM4IqqCvwu-n3Ifc_TF7lJdFpGrK9Ew9jynNsgNbYSZjTbBMwqBEyRMlpZNwTPe4TIC9My7rAVhlHeJ9QNP4LoeVd-VYN40a3k7DuhHtJPsKs04QGB4VdJ-L0), [2](https://www.google.com/goto?url=CAESwwEBxCJF10LrWnU26yxQK12bvKbXnNqqYYv_cJ-D4G_wD89olLeZDkFLgApVjk_Oo6bcajtL4kszCOXACrwiKem1F0RzcORok_rE1n6cLl3byUs6pVau6XshEtsASMLqKaWj40kgNeEjti61cJMo11ipfhPjQxxtGnHR00KJX7AxYo46zulCUMD_XhrC9zFDLOsQm9VKfIBIcCoioKbEEkMGikzvUqUHFNHFv49uOy0G9ppbnSNtdp1wOBN5AnxwzbLbPsY)\]**

~~**java**

```
~~**`import org.eclipse.persistence.sessions.SessionEvent;`**

~~**`import org.eclipse.persistence.sessions.SessionEventAdapter;`**

~~**`import org.eclipse.persistence.queries.DataModifyQuery;`**


~~**`public class TenantRlsSessionListener extends SessionEventAdapter \{`**


~~`    **@Override`**

~~`    **public void postBeginTransaction(SessionEvent event) \{`**

~~`        **String tenantId = TenantContext.getCurrentTenantId(); // e.g., from ThreadLocal or ScopedValue`**

~~`        **String safeTenant = (tenantId != null) ? tenantId : "";`**


~~`        **// 'true' makes the setting local to the current transaction (auto-resets on commit/rollback)`**

~~`        **DataModifyQuery query = new DataModifyQuery();`**

~~`        **query.setSQLString("SELECT set\_config('app.current\_tenant', \#tenantId, true)");`**

~~`        **query.addArgument("tenantId");`**

~~`        `

~~`        **event.getSession().executeQuery(query, java.util.Collections.singletonList(safeTenant));`**

~~`    **\}`**

~~**`\}`**
```

~~**Use code with caution.**

~~**Register the listener in `persistence.xml`:**

~~**xml**

```
~~**`\<property name="eclipselink.session-event-listener" value="com.example.TenantRlsSessionListener"/\>`**
```

~~**Use code with caution.**


~~**3. Entity Mapping & Caching Gotchas**

~~**Even with RLS active at the database level, EclipseLink's internal features require specific configuration to prevent cross-tenant bugs:**

- ~~**Keep `@Multitenant` for Defense-in-Depth. Annotate entities with `@Multitenant` and `@TenantDiscriminatorColumn(name = "tenant\_id")`. This ensures EclipseLink automatically populates `tenant\_id` on `INSERT` statements (which RLS `WITH CHECK` requires) and appends `WHERE tenant\_id = ?` in JPQL. \[[1](https://www.google.com/goto?url=CAESdQHEIkXXotq-O0NgLPaUWDM2A6beNdNOQBNdieVe_CEalHiI5qH5jBlFyf0IcYkqr0Y-yGtlb8WzeEOkFYxX4rAJ_pHAmqiWnQZQX-q_yjyG4Tn07BTzNMbTEUrrFGpE4DV5d4XMwtNt7A3uIU9mGaAmgZGTxg), [2](https://www.google.com/goto?url=CAEShQEBxCJF13Rhk30qQqy0d4s-OR1jW7X1kFPM0_mODH6pQuugt1LkehzT-q9UWKKtPOdoaxuPak_BSVwK-yM1BazTzZRUxBpBOqIsPHZhLl2bAH9LTPP-sbkw4bGalVwtuvIEYt3y7csNCARO5Zn6tjQ7w6kznSInNdz01gnWdjkL06qYC4rl)\]**

- ~~**Isolate the L2 Shared Cache. EclipseLink enables a shared Level 2 object cache by default. If Tenant A loads an entity by primary key (`em.find(Order.class, id)`), EclipseLink may serve it from memory to Tenant B without hitting PostgreSQL—completely bypassing RLS. Either set `@Cache(isolation = CacheIsolationType.ISOLATED)` on multitenant entities or disable the shared cache globally via `\<property name="eclipselink.cache.shared.default" value="false"/\>`.**

- ~~**Transaction Scope vs. Session Scope. Always pass `true` as the third argument to `set\_config` and run queries inside a transaction. If you use `false` (session-scoped) with a connection pool, a connection returned to the pool without running `DISCARD ALL` will retain the previous tenant's ID. \[[1](https://www.google.com/goto?url=CAEShQEBxCJF13Rhk30qQqy0d4s-OR1jW7X1kFPM0_mODH6pQuugt1LkehzT-q9UWKKtPOdoaxuPak_BSVwK-yM1BazTzZRUxBpBOqIsPHZhLl2bAH9LTPP-sbkw4bGalVwtuvIEYt3y7csNCARO5Zn6tjQ7w6kznSInNdz01gnWdjkL06qYC4rl), [2](https://www.google.com/goto?url=CAESwwEBxCJF10LrWnU26yxQK12bvKbXnNqqYYv_cJ-D4G_wD89olLeZDkFLgApVjk_Oo6bcajtL4kszCOXACrwiKem1F0RzcORok_rE1n6cLl3byUs6pVau6XshEtsASMLqKaWj40kgNeEjti61cJMo11ipfhPjQxxtGnHR00KJX7AxYo46zulCUMD_XhrC9zFDLOsQm9VKfIBIcCoioKbEEkMGikzvUqUHFNHFv49uOy0G9ppbnSNtdp1wOBN5AnxwzbLbPsY)\]**

- ~~**Read Queries Outside Transactions. In JPA, `SELECT` queries run without an active `@Transactional` boundary may not trigger `postBeginTransaction`. Either enforce read-only transactions (`@Transactional(readOnly = true)`) across your service layer or set the context in `postAcquireConnection` and reset it in `preReleaseConnection` using `set\_config('app.current\_tenant', '', false)`.**

~~**If you share your setup details, I can tailor the configuration code:**

- ~~**Framework (Spring Boot, Jakarta EE / WildFly, or standalone Java SE)**

- ~~**Connection pooler (HikariCP, PgBouncer in transaction mode, etc.)**

- ~~**Tenant ID type (`UUID`, `VARCHAR`, or `BIGINT`)**



