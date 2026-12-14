# staging

Runs VitaCatalog on one machine the way it would run on a server: production builds in containers, behind one HTTPS
gateway. Nothing here is reachable from another machine.

## Run it

Needs Docker and `openssl`. `check` also needs Node 26. On Windows, use Git Bash.

```sh
cd web/staging
./staging.sh up        # the first time takes a few minutes
./staging.sh seed      # sample products
./staging.sh check     # tests the running setup from the outside
./staging.sh down      # stops it and keeps the data
```

| Site | Address |
|---|---|
| Storefront | https://shop.localhost:8443 |
| Admin | https://admin.localhost:8443 |

- **Password:** `staging.sh` makes one up and writes it to `.secrets/admin-password`. To choose your own (12+ characters),
  change the file and run `docker compose up --detach --force-recreate admin-bff`.
- **Secrets** are in `.secrets/`, which Git ignores. On Linux and macOS only you can open the folder. On Windows the
  permissions of your user folder protect it.
- **Browser warning:** the certificate is made on your machine, so the browser doesn't know it. Continue anyway for these
  two addresses.
- **Start over with empty data:** `docker compose down --volumes`. This deletes the catalog of this setup.
- **Logs:** `docker compose logs --follow`. The gateway logs no addresses and no URLs, and its own error log shows only
  critical problems. If it can't reach a server, the line shows a 503 with `upstream` 502 or 504.

## What runs

```mermaid
flowchart LR
    B[Browser] -->|HTTPS 8443| G[gateway: nginx]
    G --> BFF[bff]
    G --> AB[admin-bff]
    BFF -->|catalog:read| CS[catalog-service]
    AB -->|catalog:read, catalog:write| CS
    CS --> DB[(PostgreSQL)]
    CS --> K[Kafka]
    T[tokens] -.->|renews every 5 minutes| BFF
    T -.-> AB
    CS -->|signing key| T
```

- **gateway** serves both sites, adds the security headers, limits requests and is the only open port.
- **tokens** stands in for an identity provider. Each server gets its own token, valid for 15 minutes. `catalog-service`
  asks it for the signing key and checks the issuer, as it would with a real one (ADR 0007).
- **Networks:** the gateway can't reach the catalog, the two servers can't reach each other or the database, and nothing
  behind the gateway can reach the internet.
- **Containers** of our own run without root, with a read-only file system.

`legacy-catalog` and `catalog-ai` are not part of it: neither site uses them yet.

## Before this goes on the internet

This setup is a rehearsal, not a hosting plan. Still missing:

1. **Accounts per person** in the admin site. ADR 0015 rules out the shared password for a shared environment.
2. **A real identity provider** instead of `tokens` (ADR 0007).
3. **A real domain and certificate,** and then HSTS.
4. **HTTPS between the servers** if they run on more than one machine. Calls to `catalog-service` carry the token.
5. **Database backups,** and a tested way to restore them.
6. **Monitoring and alerts.** Docker restarts a container that stops, but not one that is only unhealthy.

The READMEs of `web/bff` and `web/admin-bff` list what else is planned. With Docker Desktop, the gateway sees all callers
as one address, so the request limit (20 per second, with short bursts) counts them together.
