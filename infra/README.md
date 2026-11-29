# infra

Compose stack for local dev and the P04 pilot (ADR 010, ADR 053). See the header of `compose.yaml` for profiles.

## Public tunnel (T4.5.1)

`yotsubastp.sotsuba.id.vn` reaches the laptop's `ticketing` through a named Cloudflare Tunnel. cloudflared only dials out: no port is opened on the router or the host. TLS ends at Cloudflare (ADR 040).

**What crosses the tunnel.** `cloudflared/config.yml` is the allow-list: only `^/api/v1(/|$)` on the hostname goes to `ticketing:8080`; everything else (`/admin/v1`, `/dev/*`, `/health`, `/metrics`, other hostnames) gets 404 from cloudflared before it reaches the origin. Routing is local, so the dashboard holds none and cannot widen it by accident. Check a change with the pinned image:

```sh
docker run --rm -v "$PWD/cloudflared/config.yml:/c.yml:ro" cloudflare/cloudflared:2026.11.2 \
  tunnel --config /c.yml ingress rule https://yotsubastp.sotsuba.id.vn/admin/v1/audit   # expect http_status:404
```

**Client IP trust.** `ticketing` honours `CF-Connecting-IP` only when the TCP peer equals `TUNNEL_PEER_IP`. cloudflared has the fixed address `172.30.40.2` on a dedicated `tunnel` network (`172.30.40.0/29`) that only it and `ticketing` join, so no other container can present that source address. Host-published ports reach `ticketing` from the bridge gateway, not from that address, so a local caller cannot forge the header.

### Human steps (one time)

1. Log in and create the tunnel on the laptop (writes `~/.cloudflared/cert.pem` and `<TUNNEL_ID>.json`):
   ```sh
   cloudflared tunnel login                      # pick the sotsuba.id.vn zone
   cloudflared tunnel create yotsubastp          # prints the tunnel UUID
   cloudflared tunnel route dns yotsubastp yotsubastp.sotsuba.id.vn   # CNAME to <UUID>.cfargotunnel.com
   ```
   Without the CLI: create a tunnel in Zero Trust > Networks > Tunnels, add the DNS CNAME `yotsubastp` to `<UUID>.cfargotunnel.com` (proxied), and build the credentials file from the token: `base64 -d` it gives `{"a":..,"t":..,"s":..}`, so write `{"AccountTag":a,"TunnelID":t,"TunnelSecret":s}`. Do not add public hostnames in the dashboard; routing stays in `config.yml`.
2. Put the credentials file where Compose expects it (gitignored, never commit it):
   ```sh
   cp ~/.cloudflared/<TUNNEL_ID>.json infra/secrets/cloudflared_credentials && chmod 644 infra/secrets/cloudflared_credentials
   ```
   `cert.pem` is account-wide: keep it out of the repo and out of Compose.
3. In `infra/.env` set `CLOUDFLARED_TUNNEL_ID=<TUNNEL_ID>`.
4. Start the stack (needs the other secrets and `FIREBASE_PROJECT_ID` as usual):
   ```sh
   docker compose --profile stores --profile ticketing --profile seed --profile tunnel up --build -d
   ```
   `docker compose logs cloudflared` should show four registered connections.
5. 4G check: on a phone, turn Wi-Fi off and open `https://yotsubastp.sotsuba.id.vn/api/v1/events`. Expect the event catalog JSON. `https://yotsubastp.sotsuba.id.vn/admin/v1/audit` and `/metrics` must return 404.

If step 5 fails, diagnose in order: DNS (`dig +short yotsubastp.sotsuba.id.vn` returns Cloudflare IPs), tunnel (logs show connections; Zero Trust shows it Healthy), origin (`curl 127.0.0.1:8080/api/v1/events` on the laptop).

Stop: `docker compose --profile tunnel stop cloudflared`. Rotating the credentials means deleting the tunnel in Cloudflare, creating a new one and replacing the secret file.
