#!/usr/bin/env bash
# 打包权限系统镜像的构建上下文：本机编译后端 JAR 和两个前端（权限台账、原管理控制台），连同 Dockerfile、Nginx 配置打成 tar.gz。
# 服务器是 x86_64，基础镜像（SWR oomall-javaee）只有 amd64 版本，所以镜像在服务器上构建：
#   scp build/rbac-images-<提交号>.tar.gz root@<权限系统节点>:/root/ooad-deploy/
#   在该节点：cd /root/ooad-deploy && tar xzf rbac-images-<提交号>.tar.gz && rbac-images-<提交号>/build-images.sh
#
# 用法：deploy/permission/package-images.sh [输出目录，默认 build]
# 环境变量：SKIP_TESTS=1 打包时跳过测试；MVN_ARGS 传给 Maven（如 -Dmaven.repo.local=...）。
# 测试连接真实 MySQL：不跳过测试时须设置 TEST_DB_HOST、TEST_DB_PORT、TEST_DB_NAME、TEST_DB_USERNAME、TEST_DB_PASSWORD
# （见 src/test/resources/application-test.properties），测试账号需要该库的建表、删表权限。
set -euo pipefail
cd "$(dirname "$0")/../.."

OUT_DIR="${1:-build}"
TAG="${IMAGE_TAG:-$(git rev-parse --short=7 HEAD)}"
if [[ ! "$TAG" =~ ^[A-Za-z0-9][A-Za-z0-9_.-]*$ ]]; then
  echo "IMAGE_TAG 不是有效的 Docker 镜像标签" >&2
  exit 1
fi
if [ -z "${IMAGE_TAG:-}" ] && [ -n "$(git status --porcelain -- src frontend/src frontend/package.json frontend-access-registry/src frontend-access-registry/index.html frontend-access-registry/package.json reactive-identity-service deploy pom.xml)" ]; then
  echo "镜像输入有未提交改动。为待验收快照显式设置 IMAGE_TAG。" >&2
  exit 1
fi
read -r -a mvn_args <<< "${MVN_ARGS:-}"

mvn -B -q ${mvn_args[@]+"${mvn_args[@]}"} -f third-party/clonefactory/pom.xml install -Dmaven.test.skip=true
(cd frontend && npm ci --no-audit --no-fund && npm run build)
(cd frontend-access-registry && npm ci --no-audit --no-fund && npm run build:backend)
if [ "${SKIP_TESTS:-0}" = 1 ]; then
  mvn -B -q ${mvn_args[@]+"${mvn_args[@]}"} clean package -DskipTests
else
  mvn -B -q ${mvn_args[@]+"${mvn_args[@]}"} clean verify
fi

mvn -B -q ${mvn_args[@]+"${mvn_args[@]}"} -f reactive-identity-service/pom.xml package -DskipTests

NAME="rbac-images-${TAG}"
STAGE="$(mktemp -d)"
trap 'rm -rf "${STAGE}"' EXIT
CTX="${STAGE}/${NAME}"
mkdir -p "${CTX}/target" "${CTX}/src/main/resources/static" "${CTX}/deploy/permission" "${CTX}/deploy/reactive" "${CTX}/reactive-identity-service/target"
cp reactive-identity-service/target/reactive-identity-service-0.0.1-SNAPSHOT.jar "${CTX}/reactive-identity-service/target/"
cp deploy/reactive/Dockerfile "${CTX}/deploy/reactive/"
cp target/nified-permission-system-*.jar "${CTX}/target/"
cp -R src/main/resources/static/ui "${CTX}/src/main/resources/static/ui"
cp -R src/main/resources/static/access-registry "${CTX}/src/main/resources/static/access-registry"
cp -R deploy/permission/Dockerfile.backend deploy/permission/Dockerfile.frontend deploy/permission/nginx \
  "${CTX}/deploy/permission/"
cat > "${CTX}/build-images.sh" <<EOF
#!/bin/sh
# 在服务器上构建权限系统镜像（源码提交 ${TAG}）
set -eu
cd "\$(dirname "\$0")"
docker build -f deploy/permission/Dockerfile.backend -t cdwy/rbac-backend:${TAG} .
docker build -f deploy/permission/Dockerfile.frontend -t cdwy/rbac-frontend:${TAG} .
docker build -f deploy/reactive/Dockerfile -t cdwy/rbac-reactive:${TAG} .
echo "RBAC_REACTIVE_IMAGE=cdwy/rbac-reactive:${TAG}"
echo "RBAC_BACKEND_IMAGE=cdwy/rbac-backend:${TAG}"
echo "RBAC_FRONTEND_IMAGE=cdwy/rbac-frontend:${TAG}"
EOF
chmod +x "${CTX}/build-images.sh"
mkdir -p "${OUT_DIR}"
# 不带 macOS 扩展属性，免得服务器上的 GNU tar 解包时逐个告警
COPYFILE_DISABLE=1 tar --no-xattrs -czf "${OUT_DIR}/${NAME}.tar.gz" -C "${STAGE}" "${NAME}"
echo "已打包 ${OUT_DIR}/${NAME}.tar.gz"
