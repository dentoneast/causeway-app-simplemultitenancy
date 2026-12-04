

Google: how to create a postgresql on-superuser application role


~~**To create a secure non-superuser application role in PostgreSQL, create a standard `LOGIN` role (which defaults to `NOSUPERUSER`), connect to your target database, and grant only the required schema and table privileges. \[[1](https://www.google.com/goto?url=CAESpgEBxCJF1y65ZADpvAIIiqX77BYef_EvD0nCxXXBXa_v21L2InWyr1rkBvfSDo7npWMJYLEEbUFHO6js6pG2Oz0zOdttDY06mySU4AW94FXoRgiiJku_5eOEcMVyECj1WI8rcbc_JKO4Wcz8GJ7Intk01SCQI2BZp5yDeuEpq4dgWbFGAJJ_ZDyPGocXDA56vjHpCP2wUWj7hQNL-q8wKoXeZ8o7as_H)\]**

~~**Using a dedicated, least-privilege role prevents an application from accidentally dropping databases, altering schemas, or bypassing row-level security.**

~~**Step 1: Create the Role and Database**

~~**Connect to PostgreSQL as an administrator (such as `postgres`) and create the role without superuser privileges: \[[1](https://www.google.com/goto?url=CAEScQHEIkXXtWxoheVJuaCrNyEDS4TfSdkDKPWtYWuNfFQ-3-ywNHhlsv-aAdhr0q4uTqIBYTa8ZR7I6uYvaWqi00LWMOTTNNxj0Va125hSGngSlqUR3IGoYji25vahLyhiFwGhaWSruJV_1q7mLvE5V4ob), [2](https://www.google.com/goto?url=CAESpgEBxCJF1y65ZADpvAIIiqX77BYef_EvD0nCxXXBXa_v21L2InWyr1rkBvfSDo7npWMJYLEEbUFHO6js6pG2Oz0zOdttDY06mySU4AW94FXoRgiiJku_5eOEcMVyECj1WI8rcbc_JKO4Wcz8GJ7Intk01SCQI2BZp5yDeuEpq4dgWbFGAJJ_ZDyPGocXDA56vjHpCP2wUWj7hQNL-q8wKoXeZ8o7as_H)\]**

~~**sql**

```
~~**`-- 1. Create the application role (NOSUPERUSER, NOCREATEDB, NOCREATEROLE are defaults)`**

~~**`CREATE ROLE app\_user WITH LOGIN PASSWORD 'your\_strong\_password';`**


~~**`-- 2. Create the database (optional, if it doesn't exist yet)`**

~~**`CREATE DATABASE app\_db;`**


~~**`-- 3. Allow the role to connect to the database`**

~~**`GRANT CONNECT ON DATABASE app\_db TO app\_user;`**
```

~~**Use code with caution.**

~~**Step 2: Grant Schema & Table Access**

~~**Connect directly to your target database (`\\c app\_db` in `psql`) and grant access to the `public` schema (or your custom schema): \[[1](https://www.google.com/goto?url=CAEStQEBxCJF19pRC45iuP2X3pcCNfXpvchk6tYf9RvYBsJmThnMdI06wdrTtG-Rsk8ZWTY1BUyBv3ItEMRZYT03CiAKOogFkmeJlINFSibG7N0S16Gx35lmtx8SCrmbNttW6159t06-NM5jvEBoZFIanA0B86-OhyeUKI7YNGFg2ndaLBfT8kKjGkhXE_gvSVPH_MCxllX_UIp9WT2gdPAxJQozrmOPP1nC3RTV97vhF9ocnQt999Ho), [2](https://www.google.com/goto?url=CAESpgEBxCJF1y65ZADpvAIIiqX77BYef_EvD0nCxXXBXa_v21L2InWyr1rkBvfSDo7npWMJYLEEbUFHO6js6pG2Oz0zOdttDY06mySU4AW94FXoRgiiJku_5eOEcMVyECj1WI8rcbc_JKO4Wcz8GJ7Intk01SCQI2BZp5yDeuEpq4dgWbFGAJJ_ZDyPGocXDA56vjHpCP2wUWj7hQNL-q8wKoXeZ8o7as_H)\]**

~~**sql**

```
~~**`-- Allow the role to look up objects in the schema`**

~~**`GRANT USAGE ON SCHEMA public TO app\_user;`**


~~**`-- Grant standard CRUD permissions on all existing tables`**

~~**`GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO app\_user;`**


~~**`-- Grant sequence permissions (required for SERIAL / IDENTITY auto-increment columns)`**

~~**`GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO app\_user;`**
```

~~**Use code with caution.**

~~**Step 3: Set Default Privileges for Future Tables**

~~**Grants in Step 2 only apply to objects that *already* exist. Run `ALTER DEFAULT PRIVILEGES` so the application automatically gets access to new tables created in the future by your migration or admin role: \[[1](https://www.google.com/goto?url=CAESjwEBxCJF12KlsvEPulr1nlPdSss-4rVmP5SFZjlXbhOlEMHUYPoJg2YwVwxcELOzYSh5s-ayXzG9mp56SFenFK6Fwbtl_fPh4VRStpo5Fk4JW6Ig05QJd_-KRp9cHu2IINATIDtw04TeJR7cP3-NeE3qUrRvsyoqZSoD_Uu4zWMSAvIIPvLDCpJkdSOJEfh2VA)\]**

~~**sql**

```
~~**`-- Replace 'postgres' with whichever role runs your database migrations`**

~~**`ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public`**

~~**`GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO app\_user;`**


~~**`ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public`**

~~**`GRANT USAGE, SELECT ON SEQUENCES TO app\_user;`**
```

~~**Use code with caution.**

~~***(Note: If you omit `FOR ROLE`, PostgreSQL only applies the rule to objects created by the user currently executing the command.)* \[[1](https://www.google.com/goto?url=CAESjwEBxCJF12KlsvEPulr1nlPdSss-4rVmP5SFZjlXbhOlEMHUYPoJg2YwVwxcELOzYSh5s-ayXzG9mp56SFenFK6Fwbtl_fPh4VRStpo5Fk4JW6Ig05QJd_-KRp9cHu2IINATIDtw04TeJR7cP3-NeE3qUrRvsyoqZSoD_Uu4zWMSAvIIPvLDCpJkdSOJEfh2VA)\]**

~~**Security Best Practices**

- ~~**Separate migration roles from runtime roles. Give schema-modification rights (`CREATE`, `ALTER`, `DROP`) to a separate `app\_migrator` role used only during deployments, keeping `app\_user` strictly limited to data manipulation (`SELECT`, `INSERT`, `UPDATE`, `DELETE`).**

- ~~**PostgreSQL 15+ `public` schema rules. Starting in PostgreSQL 15, non-superusers no longer have `CREATE` privileges on the `public` schema by default, making `GRANT USAGE ON SCHEMA public` safe out of the box without letting the app create rogue tables.**

~~**If you'd like to tailor this setup further, let me know:**

- ~~**Whether the application needs to run schema migrations or only read/write data**

- ~~**Your PostgreSQL version or hosting provider (e.g., AWS RDS, Supabase, self-hosted)**

~~**I can adjust the exact permission script to match your environment.**




