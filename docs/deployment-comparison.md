# PayLink Deployment Options Comparison (One-Page Summary)

This document compares three deployment topologies for PayLink (Spring Boot application + MySQL 8.4 + RabbitMQ 3.13) from our current university team setup toward production cloud hosting. Qualitative cost tiers are used rather than synthetic dollar quotes because exact cloud billing varies continuously by region, commitment tier, egress traffic, and university free-tier credits.

---

## Side-by-Side Comparison Matrix

| Evaluation Dimension | Option A: Local Docker Compose *(Current PayLink Setup)* | Option B: Cloud Virtual Machine (Single VM + Docker Compose) | Option C: Managed Container Service (+ Managed DB & Broker) |
| :--- | :--- | :--- | :--- |
| **How It Works** | Runs `paylink-app`, `paylink-mysql`, and `paylink-rabbitmq` containers locally on a team laptop using `docker-compose.yml` and `scripts/deploy-local.*`. | Provisions one cloud Linux VM running Docker Engine + `docker-compose.yml` behind a reverse proxy (e.g., Nginx/Caddy TLS). | Deploys `paylink-app` containers on a managed orchestrator (e.g., ECS / Cloud Run / Kubernetes) backed by managed MySQL and managed RabbitMQ. |
| **Estimated Cost (Qualitative)** | **Zero infrastructure cost** (runs on existing team laptops). Best fit for development, coursework demos, and academic evaluation. | **Low recurring monthly cost** (single compute VM + persistent block disk). No separate managed database or broker service markups. | **Medium to High recurring cost** (container runtime billing plus dedicated managed MySQL, managed RabbitMQ, load balancer, and observability add-ons). |
| **Scalability** | **Very Low** — single laptop CPU/RAM/network ceiling; vertical scaling only up to host hardware. | **Low to Moderate** — vertical resizing of VM; horizontal scaling requires breaking database/broker off the single host. | **High** — stateless `paylink-app` instances auto-scale horizontally across AZs; managed DB and broker scale independently. |
| **Availability** | **Low** — stops whenever the host laptop sleeps, restarts, or disconnects from Wi-Fi/power. | **Moderate** — 24/7 cloud uptime, but single-VM hardware or OS reboot causes temporary downtime (single point of failure). | **High** — multi-AZ container scheduling, health-checked rolling updates, and managed automated DB failover. |
| **Operational Complexity** | **Low** — developers run 2 commands (`cd PayLink`, `docker compose up -d --build`) with no cloud IAM, VPCs, or DNS setup. | **Moderate** — team must manage OS security patches, firewall rules, TLS certificates, manual VM backups, and SSH access. | **Moderate to High** — simplest runtime OS patching, but requires configuring cloud IAM roles, VPC peering, secret managers, and IaC/CD credentials. |
| **Security** | **Moderate for local dev** — isolated on localhost, unprivileged container user (`paylink`), `.env` gitignored; unsuitable for public internet exposure. | **Shared responsibility** — requires strict security groups, TLS termination, SSH key hardening, unattended upgrades, and encrypted volumes. | **High (Managed baseline)** — private subnets, IAM workload identity, managed KMS secret injection, and vendor-patched OS/DB control plane. |
| **Deployment Risks** | Host resource exhaustion, OS differences (Windows vs Linux), manual deployment drift if local changes aren't clean from `main`. | Non-atomic VM updates, disk-full outages from unrotated Docker logs, risky manual edits on the live server over SSH. | Misconfigured cloud IAM/network security policies, rolling-deploy schema skew if migrations aren't backward-compatible, sudden bill spikes. |
| **Maintenance Requirements** | **Minimal** — Docker desktop updates and periodic local image/build cache pruning (never pruning `mysql_data`). | **High ongoing effort** — manual Linux kernel/Docker patching, mysqldump cron scheduling, certificate renewal monitoring. | **Low infrastructure effort / High config governance** — automated DB backups/patches handled by provider; team maintains CI/CD pipelines and manifests. |

---

## Selection Rationale for PayLink

- **Current Choice — Option A (`Local Docker Compose`):** Meets all university requirements with zero cloud billing risk, reproduces the exact MySQL `8.4` and RabbitMQ `3.13` stack validated in GitHub Actions CI, and provides automated `/actuator/health` checks plus zero-data-loss tag rollbacks via `scripts/rollback-local.*`.
- **Recommended Graduation Path — Option B -> Option C:** If PayLink later requires public 24/7 external biller callbacks (`TopUpNet` webhook), start with **Option B** using the existing `docker-compose.yml` + TLS reverse proxy, and migrate to **Option C** once high availability, zero-downtime rolling upgrades, and horizontal scaling justify managed infrastructure costs.
