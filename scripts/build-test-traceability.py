"""按源码生成第三轮追踪表。默认处理 FR-01～51；--review second 保留二轮生成方式。"""
from argparse import ArgumentParser
from collections import defaultdict
from itertools import product
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
TESTS = ROOT / "src/test/java/com/cdwy/permission"
MAIN = ROOT / "src/main/java/com/cdwy/permission"
REACTIVE = ROOT / "reactive-identity-service"
KINDS = ("等价类", "边界值", "异常")
DOC = ROOT / "docs/second-review/04-test-traceability.adoc"
REQUIREMENTS = ROOT / "docs/second-review/01-requirements.adoc"
BEGIN, END = "// tag::generated[]", "// end::generated[]"
STATUS = {"ResourceNotFoundException": 404, "ConflictException": 409, "InvalidDataException": 400}
GENERIC = {"BAD_REQUEST": 400, "UNAUTHORIZED": 401, "FORBIDDEN": 403, "DATA_CONFLICT": 409}


def requirement_names():
    names = {}
    for line in REQUIREMENTS.read_text(encoding="utf-8").splitlines():
        match = re.match(r"\|((?:N?FR)-\d+) \|([^|]+)\|", line)
        if match:
            names[match.group(1)] = match.group(2).strip()
    return names


def test_methods(third=False):
    """返回 [(类名, 方法名, 显示名, 方法体, 测试类型)]：方法体包含它调用的本类辅助方法，便于找到经辅助方法断言的错误码。"""
    methods = []
    declaration = re.compile(r"^  (?=[^ \n])(?!(?:if|for|while|switch|try|catch|return|new)\b)(?:@\w+(?:\([^)]*\))?\s+)*(?:(?:public|protected|private|static|final)\s+)*"
                             r"[\w<>\[\], ?.]+\s+(\w+)\s*\([^;{]*\)\s*(?:throws [\w., ]+)?\{", re.M)
    paths = list(TESTS.rglob("*.java"))
    if third:
        paths.extend((REACTIVE / "src/test/java").rglob("*.java"))
    support_bodies = {}
    for path in sorted((TESTS / "support").glob("*.java")):
        text = path.read_text(encoding="utf-8")
        spans = [(m.group(1), m.start(), m.group(0)) for m in declaration.finditer(text)]
        for index, (name, start, _) in enumerate(spans):
            end = spans[index + 1][1] if index + 1 < len(spans) else len(text)
            support_bodies[name] = support_bodies.get(name, "") + text[start:end]
    for path in sorted(paths):
        if path.parent.name == "support":
            continue
        text = path.read_text(encoding="utf-8")
        spans = [(m.group(1), m.start(), m.group(0)) for m in declaration.finditer(text)]
        bodies = dict(support_bodies)
        tests = []
        for index, (name, start, signature) in enumerate(spans):
            end = spans[index + 1][1] if index + 1 < len(spans) else len(text)
            head = text[max(0, start - 400):start]
            annotations = (head[head.rfind("\n\n") + 1:] if "\n\n" in head else head) + signature
            bodies[name] = bodies.get(name, "") + text[start:end]
            if re.search(r"@(?:Test|ParameterizedTest)\b", annotations):
                display = re.search(r'@DisplayName\("([^"]*)"\)', annotations)
                kinds = tuple(re.findall(r'@Tag\("([^"]+)"\)', annotations))
                tests.append((name, display.group(1) if display else "", kinds))
        for name, display, kinds in tests:
            body = bodies[name]
            for helper, helper_body in bodies.items():
                if helper != name and re.search(r"\b" + helper + r"\(", body):
                    body += helper_body
            methods.append((path.stem, name, display, body, kinds))
    return methods


def browser_tests():
    """权限台账前端的浏览器测试：返回 [(相对路径, 测试名, 测试类型)]。"""
    found = []
    for folder in ("frontend-access-registry/tests",):
        for path in sorted((ROOT / folder).glob("*.test.cjs")):
            text = path.read_text(encoding="utf-8")
            for match in re.finditer(r"(?:// 测试类型：([^\n]*)\n)?test\('([^']+)'", text):
                kinds = tuple(k for k in (match.group(1) or "").split("、") if k)
                found.append((f"{folder}/{path.name}", match.group(2), kinds))
    return found


def ddd_variants():
    """结构化测试类 -> 继承它、以 DDD 路线重跑的测试类。"""
    variants = {}
    for path in TESTS.rglob("*.java"):
        if path.parent.name == "cache":
            continue
        match = re.search(r"class (\w+) extends (\w+)", path.read_text(encoding="utf-8"))
        if match and match.group(1).startswith("Ddd"):
            variants[match.group(2)] = match.group(1)
    return variants


def cached_variants():
    """测试类 -> cache 包里继承它、按线上配置打开 MongoDB 日志与 Redis 读缓存重跑的测试类。"""
    variants = {}
    for path in (TESTS / "cache").glob("*.java"):
        match = re.search(r"class (\w+) extends (\w+)", path.read_text(encoding="utf-8"))
        if match:
            variants[match.group(2)] = match.group(1)
    return variants


def error_codes():
    codes = dict(GENERIC)
    for path in MAIN.rglob("*.java"):
        text = path.read_text(encoding="utf-8")
        for match in re.finditer(r'(ResourceNotFoundException|ConflictException|InvalidDataException)\(\s*"([A-Z_]+)"', text):
            codes.setdefault(match.group(2), STATUS[match.group(1)])
    return codes


def surefire_counts():
    counts = {}
    folders = (ROOT / "target/surefire-reports", REACTIVE / "target/surefire-reports")
    for report in (report for folder in folders for report in folder.glob("TEST-*.xml")):
        suite = ET.parse(report).getroot()
        counts[suite.attrib["name"].rsplit(".", 1)[-1]] = int(suite.attrib["tests"])
    return counts


def primary_requirement(owner, method, display):
    """以测试方法前缀或浏览器测试名首个编号判定归属；附带断言保留在后续明细。"""
    if owner.endswith(".test.cjs"):
        match = re.match(r"(FR-\d+)\b", display)
        return match.group(1) if match else None
    match = re.match(r"FR(\d+)\b|FR(\d+)_", method)
    return f"FR-{int(match.group(1) or match.group(2)):02}" if match else None


def independent_cases(cases):
    """同一需求的三个主证据使用三个不同测试标识。"""
    columns = [sorted(set(cases[kind])) for kind in KINDS]
    return next((row for row in product(*columns) if len(set(row)) == len(KINDS)), None)


def build(third=False):
    names = requirement_names()
    methods = test_methods(third)
    variants = ddd_variants()
    cached = cached_variants()
    counts = surefire_counts()
    if third:
        expected = {f"FR-{number:02}" for number in range(1, 52)}
        actual = {number for number in names if number.startswith("FR-")}
        if actual != expected:
            raise SystemExit(f"功能需求编号有缺口或超出范围：{sorted(expected ^ actual)}")

    by_requirement = defaultdict(list)
    by_kind = defaultdict(lambda: defaultdict(list))
    for owner, method, display, _, kinds in methods:
        for requirement in re.findall(r"\b(N?FR-\d+)\b", display):
            by_requirement[requirement].append((owner, method, display))
            if not third or requirement == primary_requirement(owner, method, display):
                for kind in kinds:
                    by_kind[requirement][kind].append(f"`{owner}.{method}`")
    for owner, display, kinds in browser_tests():
        for requirement in re.findall(r"\b(N?FR-\d+)\b", display):
            by_requirement[requirement].append((owner, "", display))
            if not third or requirement == primary_requirement(owner, "", display):
                for kind in kinds:
                    label = f"`{owner}` · {display}" if third else f"`{owner}`"
                    by_kind[requirement][kind].append(label)

    def routes(owner):
        if owner in {"IdentityHttpTest", "Fr49ReactiveIdentityReadTests", "Fr50ReactiveSecurityTests", "RichRoleGraphTest"}:
            return "响应式满血模型"
        if owner.endswith(".test.cjs"):
            return "浏览器（两条路线各跑一遍）"
        return "结构化 + DDD" if owner in variants else ("DDD" if owner.startswith("Ddd") else "通用")

    lines = [BEGIN, "", "=== 测试类", "",
             "`Ddd*` 类继承对应的结构化测试类，只把 `app.backend-strategy` 改为 `ddd`，同一组测试方法在两条设计路线上各跑一遍。"
             "`cache` 包里的 `Cached*` 与 `DddCached*` 类再继承统一身份需求和身份日志的测试类，按线上配置打开 MongoDB 操作日志与 Redis 读缓存，"
             "在两条路线上把同一组测试再跑一遍（表中“开读缓存”行）。", "",
             '[cols="3,1,1",options="header"]', "|===", "|测试类 |设计路线 |测试数"]
    source_counts = defaultdict(int)
    for owner, _, _, _, _ in methods:
        source_counts[owner] += 1
    for owner in sorted({m[0] for m in methods}):
        if owner.startswith("Ddd") and any(v == owner for v in variants.values()):
            continue
        variant = variants.get(owner)
        label = f"`{owner}` / `{variant}`" if variant else f"`{owner}`"
        if owner in counts or (variant and variant in counts):
            total = counts.get(owner, 0) + (counts.get(variant, 0) if variant else 0)
        else:
            total = source_counts[owner] * (2 if variant else 1) + (source_counts[variant] if variant else 0)
        lines.append(f"|{label} |{routes(owner)} |{total}")
        rerun = cached.get(owner)
        if rerun:
            rerun_variant = cached.get(variant) if variant else None
            rerun_label = f"`{rerun}` / `{rerun_variant}`" if rerun_variant else f"`{rerun}`"
            if rerun in counts or (rerun_variant and rerun_variant in counts):
                rerun_total = counts.get(rerun, 0) + (counts.get(rerun_variant, 0) if rerun_variant else 0)
            else:
                rerun_total = total
            lines.append(f"|{rerun_label} |{routes(owner)}，开读缓存 |{rerun_total}")
    def order(requirement):
        kind, number = requirement.split("-")
        return (kind == "NFR", int(number))

    lines += ["|===", "", "=== 等价类、边界值与异常", "",
              "每条功能需求都有三类测试：等价类取一组合法输入看正常结果（含停用、撤回等合法的状态变化）；"
              "边界值在长度、数量、分页、层级等界限的两侧各取一个值；异常覆盖非法输入、缺少授权、引用冲突与不存在的对象。"
              "后端测试用 `@Tag(\"等价类\")`、`@Tag(\"边界值\")`、`@Tag(\"异常\")` 标注，浏览器测试在 `test(...)` 上一行注明。"
              "非功能需求按各自的验收条件测试，见下一节。", "",
              '[cols="1,2,4,4,4",options="header"]', "|===", "|编号 |需求 |等价类 |边界值 |异常"]
    unfilled = []
    for requirement in sorted((r for r in names if r.startswith("FR-")), key=order):
        if third:
            cases = independent_cases(by_kind[requirement])
            if cases is None:
                unfilled.append(f"{requirement}: " + ", ".join(f"{kind}={len(set(by_kind[requirement][kind]))}" for kind in KINDS))
                continue
            lines.append(f"|{requirement} |{names[requirement]} |" + " |".join(cases))
            continue
        cells = []
        for kind in ("等价类", "边界值", "异常"):
            tests = sorted(set(by_kind[requirement][kind]))
            if not tests:
                raise SystemExit(f"{requirement} 缺少{kind}测试")
            cells.append(" +\n".join(tests))
        lines.append(f"|{requirement} |{names[requirement]} |" + " |".join(cells))
    if unfilled:
        raise SystemExit("无法选出独立且同需求的测试：\n" + "\n".join(unfilled))
    lines += ["|===", "", "=== 需求—测试追踪", "",
              "每个测试方法的名称以需求编号开头，`@DisplayName` 写明需求编号与验收条件；下表由测试源码生成。", "",
              '[cols="1,2,6,1",options="header"]', "|===", "|编号 |需求 |测试方法（显示名） |设计路线"]

    for requirement in sorted(set(names) | set(by_requirement), key=order):
        tests = by_requirement.get(requirement)
        if not tests:
            lines.append(f"|{requirement} |{names.get(requirement, '')} |部署后核对，见第 4 节与 link:05-deployment.adoc[部署说明] |—")
            continue
        cell = " +\n".join(
            f"`{owner}.{method}`：{display}" if method else f"`{owner}`：{display}"
            for owner, method, display in tests)
        modes = sorted({routes(owner) + ("，另开读缓存重跑" if owner in cached else "") for owner, _, _ in tests})
        lines.append(f"|{requirement} |{names.get(requirement, '')} |{cell} |{'、'.join(modes)}")
    lines += ["|===", "", "=== 错误码—测试", "",
              "表格列出源码定义的错误码及生成器能识别的直接断言；无法定位到直接断言的条目保留待核对标记。`NfrContractTests.NFR07_everyByIdEndpointRejectsMissingIds` 另行核对按 id 操作的接口遇到不存在的 id 时的契约。", "",
              '[cols="2,1,5",options="header"]', "|===", "|错误码 |HTTP |断言它的测试方法"]
    for code, status in sorted(error_codes().items()):
        hits = sorted({f"`{owner}.{method}`" for owner, method, _, body, _ in methods if f'"{code}"' in body})
        if not hits:
            hits = ["源码已定义；生成器未定位到直接断言"]
        lines.append(f"|`{code}` |{status} |{'、'.join(hits)}")
    lines += ["|===", "", END]

    document = DOC.read_text(encoding="utf-8")
    start, end = document.index(BEGIN), document.index(END) + len(END)
    DOC.write_text(document[:start] + "\n".join(lines) + document[end:], encoding="utf-8")
    print(f"{len(methods)} 个测试方法，{len(by_requirement)} 个需求编号，{len(error_codes())} 个错误码")


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--review", choices=("second", "third"), default="third")
    args = parser.parse_args()
    if args.review == "third":
        DOC = ROOT / "docs/third-review/04-test-traceability.adoc"
        REQUIREMENTS = ROOT / "docs/third-review/01-requirements.adoc"
    build(third=args.review == "third")
