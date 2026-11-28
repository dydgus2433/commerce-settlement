# AWS 배포 준비 (포트폴리오)

이 문서는 **실제 배포를 수행하지 않는다**. AWS 계정·시크릿·사용자 확인이 끝난 뒤 수동으로 진행한다.  
이 저장소의 GitHub Actions `deploy.yml`은 `workflow_dispatch` 전용이며, Secrets가 없거나 `confirm≠deploy`이면 조기 종료하고 **기본으로 아무것도 배포하지 않는다**.

## 권장 경로 (가장 단순·저렴)

**단일 EC2 + Docker Compose**를 권장한다.

| 항목 | EC2 + Compose (권장) | ECS Fargate | App Runner |
| --- | --- | --- | --- |
| 난이도 | 낮음 (SSH + compose) | 중 (클러스터·태스크·ALB) | 낮음~중 (이미지/소스 연동) |
| 운영 | 인스턴스 패치·보안그룹 직접 | 서버리스 컨테이너 | 완전 관리형 HTTPS |
| 포트폴리오 적합도 | 데모·비용 통제에 유리 | 실무 컨테이너 경험 어필 | 빠른 HTTPS 엔드포인트 |
| 대략 월비용 (상시 기동, us-east-1 기준) | t3.micro On-Demand **약 $7.6**/월 (`$0.0104/hr` × ~730h, [T3 가격표](https://aws.amazon.com/ec2/instance-types/t3/)) + EBS·퍼블릭 IPv4 등 | 0.25 vCPU + 0.5 GB 상시: Fargate 초 단위 단가 기준 **약 $9**/월 수준 ([Fargate 가격 예시 단가](https://aws.amazon.com/fargate/pricing/) `vCPU $0.000011244/s`, `GB $0.000001235/s`) + 네트워킹 | 프로비저닝 메모리 `$0.007/GB-hour` + 활성 `$0.064/vCPU-hour` + `$0.007/GB-hour` ([App Runner Pricing](https://aws.amazon.com/apprunner/pricing/)). 유휴 위주면 수십 달러 이하 가능하나 **트래픽·구성에 따라 확인 필요** |
| Free Tier | 신규 계정 Free plan 크레딧·적격 인스턴스 혜택 가능 ([Free Tier](https://aws.amazon.com/free/), [EC2 Free Tier](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/ec2-free-tier-usage.html)). **기간·한도는 계정별로 확인 필요** | Free Tier 없음 ([비교 페이지](https://aws.amazon.com/compare/app-runner-and-fargate/)) | Free Tier 없음 (동일) |

**요약:** 포트폴리오 데모는 EC2 한 대에 Docker로 JAR/이미지를 올리는 편이 설정·비용·롤백이 가장 단순하다. Fargate/App Runner는 이후 확장 옵션으로 두면 된다.

아시아 태평양(서울/도쿄) 리전 단가·환율·퍼블릭 IPv4·EBS·NAT·데이터 전송은 **확인 필요** (공식 리전별 가격표 재확인).

---

## 사전 조건 (사용자가 준비)

1. AWS 계정 (결제 수단·리전 선택, 예산 알람 권장)
2. EC2 키 페어, 보안 그룹(인바운드 22/본인 IP, 8080 또는 80/443)
3. GitHub 저장소 Secrets (이름만 아래에 정의 — **값은 커밋하지 않음**)
4. 이 PR의 CI가 green인 커밋 / 로컬 `docker build` 검증 (선택)

### GitHub Secrets (이름만)

| Secret 이름 | 용도 |
| --- | --- |
| `AWS_ACCESS_KEY_ID` | 배포용 IAM 사용자 액세스 키 (최소 권한) |
| `AWS_SECRET_ACCESS_KEY` | 위 키의 시크릿 |
| `AWS_REGION` | 예: `ap-northeast-2` |
| `EC2_HOST` | EC2 퍼블릭 DNS 또는 IP |
| `EC2_SSH_KEY` | EC2 SSH 개인키 PEM 전체 |
| `EC2_SSH_USER` | (선택) 기본 `ec2-user` 또는 `ubuntu` |

IAM은 EC2/ECR 등 **실제 쓸 API만** 허용하고, 루트 키는 쓰지 않는다.

---

## 단계별: EC2 + Compose (수동)

> 아래는 가이드다. 자동화 워크플로는 아직 AWS API를 호출하지 않는다.

### 1) 로컬/CI에서 이미지 확인

```bash
docker build -t commerce-settle:local .
docker compose up --build -d
# http://localhost:8080 헬스/API 확인 후
docker compose down
```

### 2) EC2 준비

1. Amazon Linux 2023 또는 Ubuntu LTS, **t3.micro**(또는 Free Tier 적격 타입)
2. 스토리지: gp3 8~20 GiB 정도 (요금은 [EBS 가격](https://aws.amazon.com/ebs/pricing/) — **리전별 확인 필요**)
3. 보안 그룹: SSH(22)는 본인 IP만, 앱 포트(예: 8080)는 데모용으로만 개방
4. 인스턴스에 Docker + Compose 플러그인 설치 (OS별 공식 Docker 문서 따름)

### 3) 코드/이미지 반영

SSH로 접속한 뒤 저장소를 clone 하거나, 이미지를 GHCR/ECR에 push 후 pull 한다.

```bash
# 예: 서버에서 저장소 clone 후
git pull
docker compose up --build -d
```

프로덕션 DB/Redis가 생기면 `docker-compose.yml`에 서비스를 추가하고, **비밀번호는 환경 변수·Secrets로만** 주입한다 (H2 인메모리는 데모용).

### 4) (선택) HTTPS

ALB + ACM, 또는 Caddy/nginx + Let’s Encrypt. 인증서·도메인 비용은 **확인 필요**.

### 5) 종료·비용 방지

데모 후 `docker compose down`, EC2 중지/종료, Elastic IP·미사용 볼륨 정리. Billing 알람을 켠다.

---

## GitHub Actions 배포 워크플로

- 파일: `.github/workflows/deploy.yml`
- 트리거: **Actions → Deploy (manual) → Run workflow** 만
- Secrets 누락 시: 경고 후 **exit 0**, 배포 없음
- `confirm` 입력이 `deploy`가 아니면: dry-run 메시지만 출력
- `confirm=deploy`여도: **플레이스홀더만** 실행 (AWS 리소스 생성·SSH 배포 없음)

실제 자동 배포 스텝(SSH/`aws` CLI)은 사용자 확인 후 이 파일에 추가한다.

---

## 체크리스트 (실제 배포 전)

- [ ] AWS 계정·예산 알람
- [ ] EC2 + Docker Compose 수동 기동 성공
- [ ] GitHub Secrets 값 등록 (위 이름)
- [ ] CI green 확인
- [ ] 사용자(본인)가 배포 진행을 명시적으로 확인
- [ ] 그다음 `deploy.yml`에 실제 SSH/ECR 스텝 추가 또는 콘솔에서 수동 배포
