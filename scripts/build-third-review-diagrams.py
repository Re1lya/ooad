"""从实际源码重建第三轮部署图、包图、领域模型类图、三方对比类图与顺序图。

运行：python scripts/build-third-review-diagrams.py
严格遵守 uml-class-sequence-diagrams 技能规则：
- 单一几何模型同步生成 PNG + SVG
- 类图自动校验：中心性、框体留白不重叠、连线不穿非端点框、不同边不交叉、无回折/U形线、源码符号核对
- 顺序图自动校验：独立执行条不重叠、同步消息落顶边来向端点、回复/异常从活跃执行条发出、控制片段边界不截断执行条
"""

from itertools import combinations, pairwise
from pathlib import Path
import html
import math
import re
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'docs/third-review/images'
MVC = ROOT / 'src/main/java/com/cdwy/permission'
REACTIVE = ROOT / 'reactive-identity-service/src/main/java/com/cdwy/permission/reactive'
FONT_DIR = Path('C:/Windows/Fonts')

INK = '#152d45'
MUTED = '#4a6075'
LINE = '#3d5a76'
FRAME = '#6d859c'
ACCENT = '#e7f2ff'
PAPER = '#f6f9fc'
DOMAIN_BG = '#eef7f4'
FRAG_BG = '#fbfdff'
GROUP_BG = '#f8fafc'

# 继承自 Spring Data JpaRepository 的标准方法不要求在子接口源码中显式重声明。
SPRING_DATA_METHODS = {'findById', 'findAll', 'save', 'delete', 'existsById', 'deleteById'}


class Figure:
    """单一几何模型同时生成 SVG 和 PNG。"""

    def __init__(self, width, height, title, subtitle):
        self.width, self.height = width, height
        self.image = Image.new('RGB', (width, height), 'white')
        self.draw = ImageDraw.Draw(self.image)
        self.svg = [
            f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}">',
            f'<rect width="{width}" height="{height}" fill="white"/>',
        ]
        self.text(width / 2, 20, title, 30, center=True, bold=True)
        self.text(width / 2, 62, subtitle, 16, center=True, color=MUTED)

    def _font(self, size, bold=False):
        filename = 'msyhbd.ttc' if bold else 'msyh.ttc'
        font_path = FONT_DIR / filename
        if not font_path.exists():
            font_path = Path('/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc')
        return ImageFont.truetype(str(font_path), size)

    def text(self, x, y, text, size=16, *, center=False, bold=False, limit=None, color=INK):
        font = self._font(size, bold)
        while limit and self.draw.textlength(text, font=font) > limit and size > 10:
            size -= 1
            font = self._font(size, bold)
        assert not limit or self.draw.textlength(text, font=font) <= limit + 1, (text, limit)
        self.draw.text((x, y), text, font=font, fill=color, anchor='mt' if center else 'lt')
        anchor = 'middle' if center else 'start'
        weight = 700 if bold else 400
        self.svg.append(
            f'<text x="{x:.1f}" y="{y + size:.1f}" fill="{color}" '
            f'font-family="Microsoft YaHei, Noto Sans CJK SC, sans-serif" '
            f'font-size="{size}" font-weight="{weight}" text-anchor="{anchor}">'
            f'{html.escape(text)}</text>'
        )

    def rect(self, box, fill='white', stroke=LINE, width=2, dashed=False, radius=0):
        x, y, w, h = box
        if dashed:
            if fill:
                self.draw.rectangle((x, y, x + w, y + h), fill=fill, outline=None)
            self.line([(x, y), (x + w, y), (x + w, y + h), (x, y + h), (x, y)], dashed=True, color=stroke, width=width)
            if fill:
                self.svg.insert(
                    len(self.svg) - 1,
                    f'<rect x="{x}" y="{y}" width="{w}" height="{h}" fill="{fill}" stroke="none"/>',
                )
            return
        if radius:
            self.draw.rounded_rectangle((x, y, x + w, y + h), radius=radius, fill=fill, outline=stroke, width=width)
        else:
            self.draw.rectangle((x, y, x + w, y + h), fill=fill, outline=stroke, width=width)
        rx = f' rx="{radius}" ry="{radius}"' if radius else ''
        fill_attr = fill if fill else 'none'
        self.svg.append(
            f'<rect x="{x}" y="{y}" width="{w}" height="{h}"{rx} fill="{fill_attr}" '
            f'stroke="{stroke}" stroke-width="{width}"/>'
        )

    def line(self, points, dashed=False, color=LINE, width=2):
        if dashed:
            for start, end in pairwise(points):
                length = math.dist(start, end)
                if length == 0:
                    continue
                for offset in range(0, math.ceil(length), 14):
                    t1 = min(offset / length, 1.0)
                    t2 = min((offset + 7) / length, 1.0)
                    p1 = (start[0] + (end[0] - start[0]) * t1, start[1] + (end[1] - start[1]) * t1)
                    p2 = (start[0] + (end[0] - start[0]) * t2, start[1] + (end[1] - start[1]) * t2)
                    self.draw.line([p1, p2], fill=color, width=width)
        else:
            self.draw.line(points, fill=color, width=width)
        dash = ' stroke-dasharray="7 7"' if dashed else ''
        coords = ' '.join(f'{px:.1f},{py:.1f}' for px, py in points)
        self.svg.append(
            f'<polyline points="{coords}" fill="none" stroke="{color}" stroke-width="{width}"{dash}/>'
        )

    def arrow(self, points, kind='association'):
        dashed = kind in {'dependency', 'realization', 'reply'}
        self.line(points, dashed=dashed)
        a, b = points[-2:]
        angle = math.atan2(b[1] - a[1], b[0] - a[0])
        distance = 15 if kind == 'realization' else (11 if kind == 'association' else 12)
        spread = 0.44 if kind == 'realization' else 0.42
        sides = [
            (b[0] - distance * math.cos(angle + d), b[1] - distance * math.sin(angle + d))
            for d in (-spread, spread)
        ]
        if kind in {'realization', 'sync'}:
            fill = 'white' if kind == 'realization' else LINE
            triangle = (b, *sides)
            self.draw.polygon(triangle, fill=fill, outline=LINE)
            coords = ' '.join(f'{px:.1f},{py:.1f}' for px, py in triangle)
            self.svg.append(f'<polygon points="{coords}" fill="{fill}" stroke="{LINE}" stroke-width="2"/>')
        else:
            self.line([sides[0], b, sides[1]], dashed=False)

    def save(self, name):
        OUT.mkdir(parents=True, exist_ok=True)
        self.image.save(OUT / f'{name}.png', optimize=True)
        (OUT / f'{name}.svg').write_text('\n'.join([*self.svg, '</svg>']), encoding='utf-8')


def boxes_overlap(first, second, margin=12):
    a, b, w, h = first
    x, y, v, k = second
    return max(a - margin, x) < min(a + w + margin, x + v) and max(b - margin, y) < min(b + h + margin, y + k)


def segments_cross(s1, s2):
    """检测两条正交线段是否严格相交（不含共享端点）。"""
    (x1, y1), (x2, y2) = s1
    (x3, y3), (x4, y4) = s2
    h1 = y1 == y2
    h2 = y3 == y4
    if h1 == h2:
        return False
    if h1:
        hx1, hx2, hy = min(x1, x2), max(x1, x2), y1
        vx, vy1, vy2 = x3, min(y3, y4), max(y3, y4)
    else:
        vx, vy1, vy2 = x1, min(y1, y2), max(y1, y2)
        hx1, hx2, hy = min(x3, x4), max(x3, x4), y3
    return hx1 < vx < hx2 and vy1 < hy < vy2


def validate_layout(nodes, edges, *, check_crossings=True, margin=14):
    """校验框体不重叠、连线正交不回折、不穿非端点框、不同边不交叉。"""
    items = list(nodes.items())
    for (n1, b1), (n2, b2) in combinations(items, 2):
        assert not boxes_overlap(b1, b2, margin=margin), f'框体重叠或留白不足: {n1} vs {n2}'

    all_segments = []
    for idx, edge in enumerate(edges):
        source, target, points = edge[0], edge[1], edge[2]
        assert len(points) >= 2, edge
        prev_dir = None
        for a, b in pairwise(points):
            assert a != b and (a[0] == b[0] or a[1] == b[1]), f'非正交线段: {source}->{target} {points}'
            cur_dir = ('H', 1 if b[0] > a[0] else -1) if a[1] == b[1] else ('V', 1 if b[1] > a[1] else -1)
            if prev_dir is not None:
                assert cur_dir[0] != prev_dir[0], f'存在重复拐点或回折: {source}->{target} {points}'
            prev_dir = cur_dir
            for name, (x, y, w, h) in nodes.items():
                if name in (source, target):
                    continue
                horizontal = a[1] == b[1] and y - 4 < a[1] < y + h + 4 and max(min(a[0], b[0]), x - 4) < min(max(a[0], b[0]), x + w + 4)
                vertical = a[0] == b[0] and x - 4 < a[0] < x + w + 4 and max(min(a[1], b[1]), y - 4) < min(max(a[1], b[1]), y + h + 4)
                assert not (horizontal or vertical), f'连线穿过非端点框: {source}->{target} 穿过 {name}'
            all_segments.append((idx, source, target, (a, b)))

    if check_crossings:
        for (i1, s1, t1, seg1), (i2, s2, t2, seg2) in combinations(all_segments, 2):
            if i1 == i2:
                continue
            assert not segments_cross(seg1, seg2), f'连线交叉: ({s1}->{t1}) 与 ({s2}->{t2})'


def source_exists(name, file, methods):
    text = file.read_text(encoding='utf-8')
    assert re.search(r'\b(?:class|interface|record)\s+' + re.escape(name) + r'\b', text), f'源码中缺少类型: {name} in {file}'
    for method in methods:
        ident = method.lstrip('+ -').split('(')[0].strip()
        if ident in SPRING_DATA_METHODS:
            continue
        assert re.search(r'\b' + re.escape(ident) + r'\s*\(', text), f'源码中缺少方法: {name}.{ident} in {file}'


def class_diagram(name, title, subtitle, width, height, center, definitions, edges, *, check_crossings=True):
    nodes = {label: fields[0] for label, fields in definitions.items()}
    validate_layout(nodes, edges, check_crossings=check_crossings, margin=12)
    cx, cy, cw, ch = nodes[center]
    assert abs(cx + cw / 2 - width / 2) < width * 0.11, f'中心类水平偏移过大: {center}'
    assert abs(cy + ch / 2 - height / 2) < height * 0.13, f'中心类垂直偏移过大: {center}'

    fig = Figure(width, height, title, subtitle)
    for edge in edges:
        source, target, points, kind = edge[:4]
        label = edge[4] if len(edge) > 4 else None
        if kind == 'dependency':
            assert label is None, f'依赖线禁止文字: {source}->{target}'
        fig.arrow(points, kind)
        if label:
            role, count, rx, ry, mx, my = label
            fig.text(rx, ry, role, 14, center=True, color=INK)
            fig.text(mx, my, count, 14, center=True, color=MUTED)

    for label, (box, stereotype, file, attributes, methods) in definitions.items():
        if file is not None:
            source_exists(label, file, methods)
        x, y, w, h = box
        fill = ACCENT if label == center else (DOMAIN_BG if stereotype in {'«Aggregate Root»', '«Value Object»', '«Domain Service»', '«Domain Policy»', '«Read Model»'} else PAPER)
        fig.rect(box, fill=fill)
        if stereotype:
            fig.text(x + w / 2, y + 7, stereotype, 13, center=True, color=MUTED)
        fig.text(x + w / 2, y + (26 if stereotype else 15), label, 19, center=True, bold=True, limit=w - 20)
        header_bottom = y + 54
        fig.line([(x, header_bottom), (x + w, header_bottom)])
        attr_rows = attributes or ('—',)
        split = header_bottom + 12 + len(attr_rows) * 20
        fig.line([(x, split), (x + w, split)])
        for i, line in enumerate(attr_rows):
            fig.text(x + 12, header_bottom + 7 + i * 20, line, 14, limit=w - 24)
        for i, line in enumerate(methods):
            assert split + 22 + i * 22 <= y + h, f'方法溢出类框: {label} -> {line}'
            fig.text(x + 12, split + 7 + i * 22, line, 14, limit=w - 24)

    fig.save(name)


def sequence_diagram(name, title, subtitle, width, height, participants, positions, bars, messages, fragments, *, verify_sources=()):
    """通用严格 UML 顺序图渲染与几何自检。"""
    for cls_name, file_path, methods in verify_sources:
        source_exists(cls_name, file_path, methods)

    fig = Figure(width, height, title, subtitle)
    box_w = min(236, int((positions[1] - positions[0]) * 0.90))
    top_y = 104
    box_h = 62
    lifeline_bottom = height - 28

    for idx, (label, meta) in enumerate(participants):
        x = positions[idx]
        fig.rect((x - box_w // 2, top_y, box_w, box_h), fill=PAPER)
        if meta:
            fig.text(x, top_y + 7, '«MetaClass»', 13, center=True, color=MUTED)
            fig.text(x, top_y + 28, label, 15, center=True, bold=True, limit=box_w - 14)
        else:
            fig.text(x, top_y + 20, label, 15, center=True, bold=True, limit=box_w - 14)
        fig.line([(x, top_y + box_h), (x, lifeline_bottom)], dashed=True, color=FRAME)

    # 绘制底层控制片段（不遮挡执行条和文字；tag 与 guard 留白避开所有竖直执行条）
    for frag in fragments:
        kind = frag['kind']
        x, y, w, h = frag['box']
        fig.rect((x, y, w, h), fill=FRAG_BG, stroke=FRAME, width=2)
        tag_w = frag.get('tag_w', max(68, len(kind) * 14 + 22))
        fig.rect((x, y, tag_w, 26), fill=ACCENT, stroke=FRAME, width=2)
        fig.text(x + tag_w / 2, y + 4, kind, 14, center=True, bold=True)
        guard_x = frag.get('guard_x', x + tag_w + 10)
        fig.text(guard_x, y + 4, frag['guard'], 14, bold=True, color=INK)
        if 'divider' in frag:
            dy = frag['divider']
            fig.line([(x, dy), (x + w, dy)], dashed=True, color=FRAME)
            else_x = frag.get('else_x', x + 12)
            fig.text(else_x, dy + 6, frag['else_guard'], 14, color=MUTED)

    # 校验并绘制所有执行条
    bar_half = 7
    for p_idx, intervals in bars.items():
        for (a, b), (c, d) in combinations(intervals, 2):
            assert b + 8 <= c or d + 8 <= a, f'参与者 {p_idx} 的连续执行条重叠或间距不足: {(a,b)} vs {(c,d)}'
        for top, bottom in intervals:
            assert bottom > top + 12, f'执行条过短: p={p_idx} {(top, bottom)}'
            fig.rect((positions[p_idx] - bar_half, top, bar_half * 2, bottom - top), fill=ACCENT)

    # 校验片段框边界不接触任何执行条底边/顶边
    for frag in fragments:
        fx, fy, fw, fh = frag['box']
        borders = [fy, fy + fh] + ([frag['divider']] if 'divider' in frag else [])
        for p_idx, intervals in bars.items():
            px = positions[p_idx]
            if not (fx <= px <= fx + fw):
                continue
            for top, bottom in intervals:
                for b_y in borders:
                    assert abs(top - b_y) >= 8 and abs(bottom - b_y) >= 8, (
                        f'执行条端点压到片段边框: p={p_idx} bar={(top,bottom)} border={b_y}'
                    )

    # 校验并绘制消息箭头
    for msg in messages:
        a, b, y, text, kind = msg[:5]
        label_x = msg[5] if len(msg) > 5 else None
        assert any(top <= y <= bottom for top, bottom in bars[a]), f'发送方未激活: {text}'
        if kind == 'sync':
            assert any(top == y for top, bottom in bars[b]), f'同步消息未落到接收方执行条顶边: {text}'
        else:
            assert any(top <= y <= bottom for top, bottom in bars[b]), f'回复/异常未落到接收方执行条: {text}'
        side = bar_half if a < b else -bar_half
        x1 = positions[a] + side
        x2 = positions[b] - side
        fig.arrow([(x1, y), (x2, y)], kind=kind)
        lx = label_x if label_x is not None else (x1 + x2) / 2
        span = abs(x2 - x1) - 14
        fig.text(lx, y - 22, text, 14, center=True, limit=max(span, 180))

    fig.save(name)


def topology_diagram():
    """图 1：第三轮系统部署与运行时架构（双栈 + 双网络 + 0 交叉线）。"""
    fig = Figure(
        1520,
        780,
        '第三轮系统部署与运行时架构',
        '权限系统栈（cdwy）与课程系统栈（course-project）经 javaee-proxy 联调；MongoDB 与 Redis 隔离在内部加密网 rbac-data',
    )
    # 外部共享网络 javaee-proxy（L 型轮廓准确包住 rbac-reactive 与共享 MySQL，同时将 rbac-data 排除在外）
    proxy_poly = [(350, 102), (1490, 102), (1490, 514), (1232, 514), (1232, 514), (674, 514), (674, 668), (350, 668), (350, 102)]
    fig.draw.polygon([(350, 102), (1490, 102), (1490, 514), (674, 514), (674, 668), (350, 668)], fill='#f9fbfe')
    fig.svg.append('<polygon points="350,102 1490,102 1490,514 674,514 674,668 350,668" fill="#f9fbfe" stroke="none"/>')
    fig.line([(350, 102), (1490, 102), (1490, 514), (674, 514), (674, 668), (350, 668), (350, 102)], dashed=True, color='#9bb1c7', width=2)
    fig.text(366, 108, '外部共享 Overlay 网络：javaee-proxy（含两栈应用、rbac-reactive 与共享 MySQL）', 14, bold=True, color=MUTED)

    # 内部加密网络 rbac-data（标题放在底部留白处，避开上方竖直箭头）
    fig.rect((696, 536, 520, 136), fill='#f6fbf9', stroke='#7da89b', width=2, dashed=True)
    fig.text(956, 646, '内部加密 Overlay 网络：rbac-data（仅 rbac-backend 接入）', 13, center=True, bold=True, color='#2c6e5b')

    boxes = {
        'course_redis': (375, 136, 235, 76),
        'prom': (725, 136, 275, 76),
        'course_browser': (35, 250, 250, 82),
        'course_fe': (375, 250, 235, 82),
        'course_be': (725, 250, 275, 82),
        'perm_browser': (35, 396, 250, 82),
        'nginx': (375, 396, 235, 82),
        'mvc': (725, 396, 275, 92),
        'mysql': (1175, 250, 290, 238),
        'reactive': (375, 554, 270, 86),
        'mongo': (716, 554, 225, 82),
        'redis': (972, 554, 225, 82),
    }
    labels = {
        'course_redis': ('course-mgt-redis', '课程缓存与口试预约锁'),
        'prom': ('prometheus (:9090)', '课程后端指标采集'),
        'course_browser': ('课程系统浏览器', '教师与学生入口（:80）'),
        'course_fe': ('course-mgt-frontend', 'Nginx :80 静态资源与代理'),
        'course_be': ('course-mgt-backend', '课程后端（老师镜像 :8081）'),
        'perm_browser': ('权限系统浏览器', '权限台账'),
        'nginx': ('rbac-frontend (:8080)', 'Nginx 同源读写分流'),
        'mvc': ('rbac-backend (MVC)', 'Spring MVC + JPA + Mongo + Redis'),
        'mysql': ('共享 MySQL (lab_mysql)', 'cdwy_rbac（14表+版本表/17外键）\ncourse_project'),
        'reactive': ('rbac-reactive (WebFlux)', 'WebFlux + R2DBC 高频只读 5 路由'),
        'mongo': ('rbac-mongo', 'permission_logs.request_events'),
        'redis': ('rbac-redis', 'permission-reads（TTL 5m）'),
    }

    edges = [
        ('course_browser', 'course_fe', [(285, 291), (375, 291)]),
        ('course_browser', 'nginx', [(210, 332), (210, 366), (455, 366), (455, 396)]),
        ('perm_browser', 'nginx', [(285, 437), (375, 437)]),
        ('course_fe', 'course_be', [(610, 291), (725, 291)]),
        ('course_be', 'course_redis', [(725, 268), (665, 268), (665, 174), (610, 174)]),
        ('prom', 'course_be', [(862, 212), (862, 250)]),
        ('course_be', 'mysql', [(1000, 291), (1175, 291)]),
        ('course_be', 'mvc', [(862, 332), (862, 396)]),
        ('nginx', 'mvc', [(610, 437), (725, 437)]),
        ('nginx', 'reactive', [(492, 478), (492, 554)]),
        ('mvc', 'mysql', [(1000, 442), (1175, 442)]),
        ('mvc', 'mongo', [(828, 488), (828, 554)]),
        ('mvc', 'redis', [(955, 488), (955, 518), (1084, 518), (1084, 554)]),
        ('reactive', 'mysql', [(510, 640), (510, 704), (1320, 704), (1320, 488)]),
    ]
    validate_layout(boxes, edges, check_crossings=True, margin=10)
    for _, _, pts in edges:
        fig.arrow(pts, kind='association')
    for key, box in boxes.items():
        x, y, w, h = box
        fill = ACCENT if key in {'mvc', 'reactive'} else (DOMAIN_BG if key in {'mongo', 'redis', 'mysql'} else PAPER)
        fig.rect(box, fill=fill, radius=6)
        title_y = y + (56 if key == 'mysql' else 13)
        fig.text(x + w / 2, title_y, labels[key][0], 17, center=True, bold=True, limit=w - 16)
        for idx, sub in enumerate(labels[key][1].split('\n')):
            fig.text(x + w / 2, title_y + 34 + idx * 24, sub, 13, center=True, limit=w - 16, color=MUTED)

    fig.text(335, 344, 'CORS /auth/*', 13, center=True, color=MUTED)
    fig.text(668, 414, '写/CORS', 13, center=True, color=MUTED)
    fig.text(544, 492, '同源 GET', 13, center=True, color=MUTED)
    fig.text(945, 354, 'IDENTITY_BASE_URL', 13, center=True, color=MUTED)
    fig.text(955, 682, 'R2DBC 只读共享库', 13, center=True, color=MUTED)
    fig.text(760, 738, '部署配置：deploy/stack.yml（cdwy 栈）与 deploy/course/stack.yml（course-project 栈）；密钥统一经 Docker Secret configtree 注入。', 14, center=True, color=MUTED)
    fig.save('packages-and-deployment')


def package_architecture_diagram():
    """图 2：第三轮代码分层与三种后端实现包图（对齐 course-project-mgt §9.1）。"""
    fig = Figure(
        1540,
        820,
        '代码分层与三种后端实现包图',
        '主工程通过 app.backend-strategy 切换 structured / ddd；独立模块 reactive-identity-service 以满血模型提供高频只读接口',
    )
    # 两个工程外框
    fig.rect((35, 108, 1060, 660), fill='#fafcff', stroke='#7f9bb5', width=2, dashed=True)
    fig.text(52, 116, '主工程：nified-permission-system（Spring MVC + JPA + MongoDB + Redis + Security）', 15, bold=True, color=INK)

    fig.rect((1130, 108, 375, 660), fill='#f7fbf9', stroke='#6fa08e', width=2, dashed=True)
    fig.text(1144, 117, '独立模块：reactive-identity-service（WebFlux+R2DBC）', 14, bold=True, color='#235d4c', limit=352)

    boxes = {
        'controller': (80, 158, 965, 76),
        'port': (80, 276, 965, 74),
        'structured': (80, 400, 315, 112),
        'ddd_app': (425, 400, 305, 92),
        'ddd_domain': (425, 532, 305, 92),
        'shared_infra': (760, 400, 285, 112),
        'jpa_repo': (80, 658, 315, 84),
        'jpa_adapter': (425, 658, 305, 84),
        'entity': (760, 658, 285, 84),
        'r_api': (1165, 175, 305, 96),
        'r_domain': (1165, 360, 305, 150),
        'r_infra': (1165, 598, 305, 126),
    }
    labels = {
        'controller': ('接口层：controller.* · dto.* · vo.* · config', 'HTTP 契约、Bean Validation、DTO/VO 映射（CloneFactory）、SecurityConfig 过滤链（认证 + ApiAccessManager）'),
        'port': ('共享用例端口：service.port.{auth,user,role,permission,resource,rbac,identity,directory,audit}', '12 个双实现业务 UseCase + RoleGraphUseCase + IntegrityUseCase + OperationalLogUseCase（零 JPA 依赖）'),
        'structured': ('结构化实现（structured）', 'service.{auth,user,role,rbac,\nidentity,directory,...}\nservice.structured.rbac'),
        'ddd_app': ('DDD 应用层（ddd）', 'service.ddd.application.*\n用例编排、事务边界'),
        'ddd_domain': ('DDD 领域层（ddd）', 'service.ddd.domain.model\nservice.ddd.domain.repository'),
        'shared_infra': ('第三轮横切基础设施', 'infrastructure.integrity (AES/HMAC)\ninfrastructure.cache (Redis 版本表)\ninfrastructure.logging.mongo'),
        'jpa_repo': ('Spring Data JPA 仓储', 'repository.*\n12 个 JpaRepository'),
        'jpa_adapter': ('DDD 持久化适配器', 'infrastructure.persistence\n8 个 Jpa*Adapter（CloneFactory）'),
        'entity': ('JPA 实体与共享真值', 'entity.*（14 业务表 + SignatureListener）\nsys_data_version（39 触发器）'),
        'r_api': ('响应式路由与安全层', 'reactive.api.IdentityRoutes\nReactiveIdentityConfiguration\nAuthenticationWebFilter'),
        'r_domain': ('满血领域层（FullPower）', 'RichAccount · RichApplication\nRichRoleGraph\nIdentityRepository · Integrity'),
        'r_infra': ('R2DBC 基础设施层', 'MysqlIdentityRepository\nSharedIntegrity (AES/HMAC)\nSpring Data R2DBC DatabaseClient'),
    }

    edges = [
        # 主工程内依赖（均为清晰正交、0 交叉）
        ('controller', 'port', [(560, 234), (560, 276)], 'dependency'),
        ('structured', 'port', [(237, 400), (237, 350)], 'realization'),
        ('ddd_app', 'port', [(577, 400), (577, 350)], 'realization'),
        ('shared_infra', 'port', [(902, 400), (902, 350)], 'realization'),
        ('ddd_app', 'ddd_domain', [(577, 492), (577, 532)], 'dependency'),
        ('structured', 'jpa_repo', [(237, 512), (237, 658)], 'dependency'),
        ('jpa_adapter', 'ddd_domain', [(577, 658), (577, 624)], 'realization'),
        ('jpa_adapter', 'jpa_repo', [(425, 700), (395, 700)], 'dependency'),
        ('jpa_adapter', 'entity', [(730, 700), (760, 700)], 'dependency'),
        ('shared_infra', 'entity', [(902, 512), (902, 658)], 'dependency'),
        # 响应式模块内依赖
        ('r_api', 'r_domain', [(1317, 271), (1317, 360)], 'dependency'),
        ('r_infra', 'r_domain', [(1317, 598), (1317, 510)], 'realization'),
    ]
    validate_layout(boxes, edges, check_crossings=True, margin=12)
    for _, _, pts, kind in edges:
        fig.arrow(pts, kind=kind)
    for key, box in boxes.items():
        x, y, w, h = box
        fill = ACCENT if key in {'port', 'ddd_domain', 'r_domain'} else (DOMAIN_BG if key in {'shared_infra', 'r_infra'} else PAPER)
        fig.rect(box, fill=fill, radius=6)
        fig.text(x + w / 2, y + 10, labels[key][0], 16, center=True, bold=True, limit=w - 18)
        for i, ln in enumerate(labels[key][1].split('\n')):
            fig.text(x + w / 2, y + 38 + i * 21, ln, 13, center=True, color=MUTED, limit=w - 18)

    fig.text(770, 782, '边界守护：DualDesignBoundaryTests 强制禁止 controller 依赖实现、禁止 ddd.application/domain 依赖 JPA；RichRoleGraphTest 禁止阻塞调用。', 14, center=True, color=MUTED)
    fig.save('package-architecture')


def domain_model_ddd_diagram():
    """图 3：统一权限管理系统 DDD 领域模型类图（标准 stereotype，属性逐行，无外键重复）。"""
    m = MVC / 'service/ddd/domain/model'
    specs = {
        'AuthorizationSnapshot': (
            (590, 495, 390, 216),
            '«Domain Service»',
            m / 'AuthorizationSnapshot.java',
            (),
            (
                '+ assertCanInherit(senior, inherited): void',
                '+ effectiveRoles(assigned): List<AccessRole>',
                '+ grantedIn(systemId, assigned): List<View>',
                '+ origins(assigned): List<PermissionOrigin>',
            ),
        ),
        'Account': (
            (55, 115, 345, 348),
            '«Aggregate Root»',
            m / 'Account.java',
            (
                '- id: Long',
                '- username: String',
                '- displayName: String',
                '- enabled: boolean',
                '- trusted: boolean',
                '- credentialVersion: long',
                '- kind: String',
                '- expiresAt: Instant',
            ),
            (
                '+ usable(now): boolean',
                '+ changeStatus(actor, value): void',
                '+ resetPassword(hash): void',
                '+ logout(): void',
            ),
        ),
        'AccessWindow': (
            (55, 535, 345, 198),
            '«Value Object»',
            m / 'AccessWindow.java',
            (
                '- externalDays: int',
                '- temporaryDays: int',
                '- zone: ZoneId',
                '- today: LocalDate',
            ),
            ('+ expiry(type, day): Instant',),
        ),
        'DepartmentNode': (
            (55, 815, 345, 226),
            '«Aggregate Root»',
            m / 'DepartmentNode.java',
            (
                '- id: Long',
                '- code: String',
                '- name: String',
            ),
            (
                '+ assignDefaultCode(): boolean',
                '+ relocate(name, parent, nodes): void',
                '+ assertDeletable(referenced): void',
            ),
        ),
        'AccessRole': (
            (610, 115, 350, 224),
            '«Aggregate Root»',
            m / 'AccessRole.java',
            (
                '- id: Long',
                '- code: String',
                '- name: String',
                '- enabled: boolean',
            ),
            (
                '+ assertActiveForInheritance(): void',
                '+ changeStatus(value, builtIn): void',
            ),
        ),
        'RoleGraph': (
            (590, 825, 390, 196),
            '«Value Object»',
            m / 'RoleGraph.java',
            (),
            (
                '+ shouldInherit(senior, inherited): boolean',
                '+ assertCanInherit(senior, inherited): void',
                '+ effectivePaths(root): List<Path>',
            ),
        ),
        'PermissionDirectory': (
            (1140, 488, 370, 192),
            '«Domain Service»',
            m / 'PermissionDirectory.java',
            (),
            (
                '+ usable(id): boolean',
                '+ view(id): PermissionData.View',
                '+ tree(exact): List<PermissionData.Tree>',
            ),
        ),
        'FrontendPermission': (
            (1140, 115, 370, 244),
            '«Aggregate Root»',
            m / 'FrontendPermission.java',
            (
                '- id: Long',
                '- code: String',
                '- kind: String',
                '- menuPath: String',
                '- active: boolean',
            ),
            (
                '+ edit(name, type, path, ...): void',
                '+ assertBindable(resource): void',
            ),
        ),
        'ManagedSystem': (
            (1140, 745, 370, 224),
            '«Aggregate Root»',
            m / 'ManagedSystem.java',
            (
                '- id: Long',
                '- code: String',
                '- name: String',
                '- enabled: boolean',
            ),
            (
                '+ changeStatus(value, builtIn): void',
                '+ audience(requested, target, known): List',
            ),
        ),
        'ProtectedResource': (
            (1140, 1005, 370, 264),
            '«Aggregate Root»',
            m / 'ProtectedResource.java',
            (
                '- id: Long',
                '- code: String',
                '- operationId: String',
                '- method: String',
                '- path: String',
                '- active: boolean',
            ),
            (
                '+ authorityCode(): Optional<String>',
                '+ callableBy(granted, bound): boolean',
            ),
        ),
    }

    edges = [
        ('Account', 'AccessWindow', [(227, 463), (227, 535)], 'dependency'),
        ('Account', 'DepartmentNode', [(400, 285), (506, 285), (506, 928), (400, 928)], 'association', ('department', '0..1', 454, 902, 454, 934)),
        ('AuthorizationSnapshot', 'AccessRole', [(785, 495), (785, 339)], 'association', ('roles', '0..*', 748, 360, 810, 360)),
        ('AuthorizationSnapshot', 'RoleGraph', [(785, 711), (785, 825)], 'association', ('graph', '1', 748, 794, 808, 794)),
        ('AuthorizationSnapshot', 'PermissionDirectory', [(980, 584), (1140, 584)], 'association', ('directory', '1', 1076, 560, 1076, 590)),
        ('PermissionDirectory', 'FrontendPermission', [(1325, 488), (1325, 359)], 'association', ('nodes', '0..*', 1284, 380, 1354, 380)),
        ('PermissionDirectory', 'ManagedSystem', [(1325, 680), (1325, 745)], 'association', ('systems', '0..*', 1280, 712, 1356, 712)),
        ('FrontendPermission', 'ProtectedResource', [(1510, 235), (1562, 235), (1562, 1137), (1510, 1137)], 'dependency'),
    ]
    class_diagram(
        'domain-model-ddd',
        '统一权限管理系统 DDD 领域模型类图',
        '统一业务域内的核心聚合根、值对象与领域服务（RBAC2 约束聚合与策略模型独立见图 4，属性区不重复外键）',
        1615,
        1305,
        'AuthorizationSnapshot',
        specs,
        edges,
    )


def duty_diagram():
    """图 4：RBAC2 职责约束领域模型与策略类图（开闭原则 OCP 扩展点）。"""
    domain = MVC / 'service/ddd/domain/model'
    repo = MVC / 'service/ddd/domain/repository'
    specs = {
        'ConstraintPolicy': (
            (565, 386, 390, 168),
            '«Domain Service»',
            domain / 'ConstraintPolicy.java',
            (),
            (
                '+ define(kind, scope, max, members): ConstraintRule',
                '+ requireNew(rule, existing): void',
                '+ enforce(rules, snapshot): void',
            ),
        ),
        'DddDutyService': (
            (575, 118, 370, 188),
            '',
            MVC / 'service/ddd/application/rbac/DddDutyService.java',
            (),
            (
                '+ list(): List<View>',
                '+ create(input): View',
                '+ status(id, enabled): void',
                '+ validate(): void',
            ),
        ),
        'ConstraintCatalog': (
            (65, 118, 355, 188),
            '«interface»',
            repo / 'ConstraintCatalog.java',
            (),
            (
                '+ all(): List<ConstraintRule>',
                '+ find(id): Optional<ConstraintRule>',
                '+ save(value): ConstraintRule',
                '+ delete(id): void',
            ),
        ),
        'ConstraintRule': (
            (65, 358, 355, 266),
            '«Aggregate Root»',
            domain / 'ConstraintRule.java',
            (
                '- id: Long',
                '- kind: String',
                '- scope: String',
                '- maximum: Integer',
                '- members: List<Long>',
                '- enabled: boolean',
            ),
            (
                '+ restore(id, kind, scope, ...): ConstraintRule',
                '+ changeStatus(value): void',
                '+ targetsPermissions(): boolean',
            ),
        ),
        'ConstraintSet': (
            (65, 680, 355, 188),
            '«Read Model»',
            domain / 'ConstraintSet.java',
            (),
            (
                '+ directCount(scope, members): long',
                '+ rolesOfUsers(): Stream<Set<Long>>',
                '+ permissionsOfRoles(): Stream<Set<Long>>',
                '+ permissionsOfUsers(): Stream<Set<Long>>',
            ),
        ),
        'AssignmentConstraint': (
            (1100, 376, 355, 188),
            '«interface»',
            domain / 'AssignmentConstraint.java',
            (),
            (
                '+ kind(): String',
                '+ accepts(rule): boolean',
                '+ validate(rule, snapshot): void',
                '+ same(a, b): boolean',
            ),
        ),
        'Cardinality': (
            (1100, 126, 355, 170),
            '«Domain Policy»',
            domain / 'Cardinality.java',
            (),
            (
                '+ kind(): String',
                '+ accepts(rule): boolean',
                '+ validate(rule, snapshot): void',
            ),
        ),
        'SeparationOfDuty': (
            (1100, 680, 355, 188),
            '«Domain Policy»',
            domain / 'SeparationOfDuty.java',
            (),
            (
                '+ kind(): String',
                '+ accepts(rule): boolean',
                '+ same(a, b): boolean',
                '+ validate(rule, snapshot): void',
            ),
        ),
        'Prerequisite': (
            (585, 680, 350, 188),
            '«Domain Policy»',
            domain / 'Prerequisite.java',
            (),
            (
                '+ kind(): String',
                '+ accepts(rule): boolean',
                '+ same(a, b): boolean',
                '+ validate(rule, snapshot): void',
            ),
        ),
    }
    edges = [
        ('DddDutyService', 'ConstraintCatalog', [(575, 212), (420, 212)], 'association', ('rules', '1', 468, 188, 468, 218)),
        ('DddDutyService', 'ConstraintPolicy', [(760, 306), (760, 386)], 'association', ('policy', '1', 722, 352, 784, 352)),
        ('ConstraintPolicy', 'ConstraintRule', [(565, 452), (420, 452)], 'dependency'),
        ('ConstraintPolicy', 'ConstraintSet', [(565, 520), (495, 520), (495, 774), (420, 774)], 'dependency'),
        ('ConstraintPolicy', 'AssignmentConstraint', [(955, 470), (1100, 470)], 'association', ('strategies', '1..*', 1044, 446, 1044, 476)),
        ('Cardinality', 'AssignmentConstraint', [(1277, 296), (1277, 376)], 'realization'),
        ('SeparationOfDuty', 'AssignmentConstraint', [(1277, 680), (1277, 564)], 'realization'),
        ('Prerequisite', 'AssignmentConstraint', [(760, 680), (760, 622), (1185, 622), (1185, 564)], 'realization'),
    ]
    class_diagram(
        'rbac2-policies',
        'RBAC2 职责约束领域模型与策略类图（开闭原则扩展点）',
        'ConstraintPolicy 领域服务居中编排 ConstraintRule 聚合与 AssignmentConstraint 策略接口，领域层零 Spring 依赖',
        1520,
        920,
        'ConstraintPolicy',
        specs,
        edges,
    )


def structured_auth_me_class_diagram():
    """图 5：GET /auth/me 结构化设计类图（ApplicationIdentityService 居中）。"""
    repo = MVC / 'repository'
    specs = {
        'ApplicationIdentityUseCase': (
            (545, 108, 410, 178),
            '«interface»',
            MVC / 'service/port/identity/ApplicationIdentityUseCase.java',
            (),
            (
                '+ current(userId, systemCode): Current',
                '+ permitted(userId, systemCode, perm): boolean',
                '+ apiPermission(userId, code, opId): ApiCheck',
            ),
        ),
        'ApplicationIdentityService': (
            (545, 355, 410, 228),
            '',
            MVC / 'service/identity/ApplicationIdentityService.java',
            (),
            (
                '+ current(userId, systemCode): Current',
                '- effectiveRoles(userId): List<Role>',
                '- granted(effective, app): List<Permission>',
                '- requireSystem(code): BusinessSystem',
                '- requireUser(id): UserAccount',
            ),
        ),
        'BusinessSystemRepository': (
            (45, 190, 365, 145),
            '«interface»',
            repo / 'system/BusinessSystemRepository.java',
            (),
            ('+ findByCode(code): Optional<BusinessSystem>',),
        ),
        'UserAccountRepository': (
            (45, 398, 365, 145),
            '«interface»',
            repo / 'user/UserAccountRepository.java',
            (),
            ('+ findById(id): Optional<UserAccount>',),
        ),
        'UserRoleRepository': (
            (45, 610, 365, 145),
            '«interface»',
            repo / 'rbac/UserRoleRepository.java',
            (),
            ('+ findAllByUser_Id(id): List<UserRole>',),
        ),
        'RoleHierarchyService': (
            (1090, 190, 375, 165),
            '',
            MVC / 'service/rbac/RoleHierarchyService.java',
            (),
            (
                '+ graph(): Map<Long, List<Role>>',
                '+ resolve(assigned, graph): List<ResolvedRole>',
            ),
        ),
        'RolePermissionRepository': (
            (1090, 398, 375, 150),
            '«interface»',
            repo / 'rbac/RolePermissionRepository.java',
            (),
            ('+ findAllByRole_IdInAndPermission_System_IdOrderById(...): List',),
        ),
        'PermissionApiRepository': (
            (1090, 610, 375, 150),
            '«interface»',
            repo / 'rbac/PermissionApiRepository.java',
            (),
            ('+ findBoundResources(systemId, permIds): List<ApiResource>',),
        ),
    }
    edges = [
        ('ApplicationIdentityService', 'ApplicationIdentityUseCase', [(750, 355), (750, 286)], 'realization'),
        ('ApplicationIdentityService', 'BusinessSystemRepository', [(545, 410), (478, 410), (478, 262), (410, 262)], 'association', ('systems', '1', 442, 238, 442, 268)),
        ('ApplicationIdentityService', 'UserAccountRepository', [(545, 470), (410, 470)], 'association', ('users', '1', 452, 446, 452, 476)),
        ('ApplicationIdentityService', 'UserRoleRepository', [(545, 530), (478, 530), (478, 682), (410, 682)], 'association', ('userRoles', '1', 444, 658, 444, 688)),
        ('ApplicationIdentityService', 'RoleHierarchyService', [(955, 410), (1020, 410), (1020, 272), (1090, 272)], 'association', ('hierarchy', '1', 1054, 248, 1054, 278)),
        ('ApplicationIdentityService', 'RolePermissionRepository', [(955, 470), (1090, 470)], 'association', ('rolePermissions', '1', 1030, 446, 1030, 476)),
        ('ApplicationIdentityService', 'PermissionApiRepository', [(955, 530), (1020, 530), (1020, 685), (1090, 685)], 'association', ('bindings', '1', 1054, 661, 1054, 691)),
    ]
    class_diagram(
        'class-structured-auth-me',
        'GET /auth/me 结构化设计类图',
        'ApplicationIdentityService 居中，按事务脚本直接编排 5 个 JPA Repository 与 RoleHierarchyService',
        1510,
        800,
        'ApplicationIdentityService',
        specs,
        edges,
    )


def structured_auth_me_sequence_diagram():
    """图 6：GET /auth/me 结构化顺序图。"""
    participants = [
        ('obj: 调用者', False),
        ('svc: ApplicationIdentityService', False),
        ('systems: BusinessSystemRepository', False),
        ('users: UserAccountRepository', False),
        ('userRoles: UserRoleRepository', False),
        ('hierarchy: RoleHierarchyService', False),
        ('rolePerms: RolePermissionRepository', False),
        ('bindings: PermissionApiRepository', False),
    ]
    positions = [132, 392, 652, 912, 1172, 1432, 1692, 1952]
    bars = {
        0: [(196, 1028)],
        1: [(214, 1012)],
        2: [(255, 295)],
        3: [(416, 456)],
        4: [(562, 602)],
        5: [(516, 548), (664, 700)],
        6: [(768, 808)],
        7: [(854, 894)],
    }
    fragments = [
        {'kind': 'opt', 'guard': '[应用不存在]', 'box': (36, 308, 425, 74), 'tag_w': 68, 'guard_x': 152},
        {'kind': 'opt', 'guard': '[app.getEnabled() && user.usable(now)]', 'box': (280, 472, 1748, 466), 'tag_w': 70, 'guard_x': 410},
        {'kind': 'loop', 'guard': '[每条可信 UserRole (trusted == true)]', 'box': (296, 616, 1200, 108), 'tag_w': 74, 'guard_x': 410},
    ]
    messages = [
        (0, 1, 214, '1 current(userId, systemCode)', 'sync'),
        (1, 2, 255, '2 app = findByCode(systemCode)', 'sync'),
        (1, 0, 356, '抛出 404 SYSTEM_NOT_FOUND', 'reply'),
        (1, 3, 416, '3 user = findById(userId)', 'sync', 522),
        (1, 5, 516, '4 graph = graph()', 'sync', 782),
        (1, 4, 562, '5 grants = findAllByUser_Id(userId)', 'sync', 782),
        (1, 5, 664, '6 resolved = resolve(grant.getRole(), graph)', 'sync', 782),
        (1, 6, 768, '7 perms = findAllByRole_IdInAndPermission_System_IdOrderById(...)', 'sync', 1042),
        (1, 7, 854, '8 res = findBoundResources(appId, permIds)', 'sync', 1042),
        (1, 0, 988, 'IdentityData.Current', 'reply'),
    ]
    sequence_diagram(
        'sequence-structured-auth-me',
        'GET /auth/me 结构化顺序图',
        '服务方法按步骤顺序调用 JPA 仓储；未捕获异常由抛出点直接返回调用者，每条可信用户角色在 loop 内展开继承',
        2084,
        1064,
        participants,
        positions,
        bars,
        messages,
        fragments,
        verify_sources=[
            ('ApplicationIdentityService', MVC / 'service/identity/ApplicationIdentityService.java', ['current()', 'effectiveRoles()', 'granted()']),
            ('RoleHierarchyService', MVC / 'service/rbac/RoleHierarchyService.java', ['graph()', 'resolve()']),
        ],
    )


def ddd_auth_me_class_diagram():
    """图 7：GET /auth/me DDD 设计类图（DddApplicationIdentityService 居中）。"""
    repo = MVC / 'service/ddd/domain/repository'
    model = MVC / 'service/ddd/domain/model'
    specs = {
        'ApplicationIdentityUseCase': (
            (555, 108, 430, 178),
            '«interface»',
            MVC / 'service/port/identity/ApplicationIdentityUseCase.java',
            (),
            (
                '+ current(userId, systemCode): Current',
                '+ permitted(userId, systemCode, perm): boolean',
                '+ apiPermission(userId, code, opId): ApiCheck',
            ),
        ),
        'DddApplicationIdentityService': (
            (555, 355, 430, 210),
            '',
            MVC / 'service/ddd/application/identity/DddApplicationIdentityService.java',
            (),
            (
                '+ current(userId, systemCode): Current',
                '- roleContext(userId): RoleContext',
                '- snapshot(app, context): AuthorizationSnapshot',
                '- usable(app, account): boolean',
            ),
        ),
        'SystemCatalog': (
            (40, 175, 360, 136),
            '«interface»',
            repo / 'SystemCatalog.java',
            (),
            ('+ findByCode(code): Optional<ManagedSystem>',),
        ),
        'AccountRepository': (
            (40, 345, 360, 136),
            '«interface»',
            repo / 'AccountRepository.java',
            (),
            ('+ find(id): Optional<Account>',),
        ),
        'RoleCatalog': (
            (40, 515, 360, 136),
            '«interface»',
            repo / 'RoleCatalog.java',
            (),
            ('+ findAll(ids): List<AccessRole>',),
        ),
        'PermissionCatalog': (
            (1140, 175, 370, 136),
            '«interface»',
            repo / 'PermissionCatalog.java',
            (),
            ('+ forSystem(systemId): List<FrontendPermission>',),
        ),
        'AssignmentRepository': (
            (1140, 345, 370, 178),
            '«interface»',
            repo / 'AssignmentRepository.java',
            (),
            (
                '+ rolesOf(userId): List<Long>',
                '+ hierarchyFrom(ids): List<Link>',
                '+ rolePermissionsFor(ids, appId): List<Link>',
            ),
        ),
        'ResourceCatalog': (
            (1140, 550, 370, 136),
            '«interface»',
            repo / 'ResourceCatalog.java',
            (),
            ('+ boundTo(systemId, permIds): List<ProtectedResource>',),
        ),
        'AuthorizationSnapshot': (
            (375, 715, 365, 168),
            '«Domain Service»',
            model / 'AuthorizationSnapshot.java',
            (),
            (
                '+ effectiveRoles(assigned): List<AccessRole>',
                '+ grantedIn(systemId, assigned): List<View>',
            ),
        ),
        'ProtectedResource': (
            (780, 715, 340, 168),
            '«Aggregate Root»',
            model / 'ProtectedResource.java',
            (
                '- code: String',
                '- active: boolean',
            ),
            ('+ authorityCode(): Optional<String>',),
        ),
    }
    edges = [
        ('DddApplicationIdentityService', 'ApplicationIdentityUseCase', [(770, 355), (770, 286)], 'realization'),
        ('DddApplicationIdentityService', 'SystemCatalog', [(555, 395), (476, 395), (476, 243), (400, 243)], 'association', ('systems', '1', 436, 219, 436, 249)),
        ('DddApplicationIdentityService', 'AccountRepository', [(555, 418), (400, 418)], 'association', ('accounts', '1', 438, 394, 438, 424)),
        ('DddApplicationIdentityService', 'RoleCatalog', [(555, 515), (476, 515), (476, 583), (400, 583)], 'association', ('roles', '1', 438, 559, 438, 589)),
        ('DddApplicationIdentityService', 'PermissionCatalog', [(985, 395), (1062, 395), (1062, 243), (1140, 243)], 'association', ('permissions', '1', 1098, 219, 1098, 249)),
        ('DddApplicationIdentityService', 'AssignmentRepository', [(985, 442), (1140, 442)], 'association', ('assignments', '1', 1074, 418, 1074, 448)),
        ('DddApplicationIdentityService', 'ResourceCatalog', [(985, 515), (1062, 515), (1062, 618), (1140, 618)], 'association', ('resources', '1', 1100, 594, 1100, 624)),
        ('DddApplicationIdentityService', 'AuthorizationSnapshot', [(655, 565), (655, 715)], 'dependency'),
        ('DddApplicationIdentityService', 'ProtectedResource', [(885, 565), (885, 715)], 'dependency'),
    ]
    class_diagram(
        'class-ddd-auth-me',
        'GET /auth/me DDD 设计类图',
        'DddApplicationIdentityService 仅依赖领域仓储端口并编排 AuthorizationSnapshot 与 ProtectedResource，零 JPA 依赖',
        1550,
        920,
        'DddApplicationIdentityService',
        specs,
        edges,
    )


def ddd_auth_me_sequence_diagram():
    """图 8：GET /auth/me DDD 顺序图。"""
    participants = [
        ('obj: 调用者', False),
        ('svc: DddApplicationIdentityService', False),
        ('systems: SystemCatalog', False),
        ('accounts: AccountRepository', False),
        ('assigns: AssignmentRepository', False),
        ('roles: RoleCatalog', False),
        ('snapshot: AuthorizationSnapshot', False),
        ('resources: ResourceCatalog', False),
    ]
    positions = [132, 392, 652, 912, 1172, 1432, 1692, 1952]
    bars = {
        0: [(196, 1022)],
        1: [(214, 1006)],
        2: [(252, 290)],
        3: [(335, 373)],
        4: [(452, 490), (618, 654), (715, 750)],
        5: [(558, 594)],
        6: [(792, 830), (846, 882)],
        7: [(906, 942)],
    }
    fragments = [
        {'kind': 'opt', 'guard': '[app.getEnabled() && account.usable(now)]', 'box': (280, 396, 1748, 562), 'tag_w': 70, 'guard_x': 410},
        {'kind': 'loop', 'guard': '[!frontier.isEmpty() 按层展开启用角色]', 'box': (296, 514, 1200, 162), 'tag_w': 74, 'guard_x': 410},
    ]
    messages = [
        (0, 1, 214, '1 current(userId, systemCode)', 'sync'),
        (1, 2, 252, '2 app = findByCode(systemCode)', 'sync'),
        (1, 3, 335, '3 account = find(userId)', 'sync', 522),
        (1, 4, 452, '4 assigned = rolesOf(userId)', 'sync', 782),
        (1, 5, 558, '5 batch = findAll(pending)', 'sync', 782),
        (1, 4, 618, '6 outgoing = hierarchyFrom(enabled)', 'sync', 782),
        (1, 4, 715, '7 grants = rolePermissionsFor(roleIds, appId)', 'sync', 782),
        (1, 6, 792, '8 roleCodes = effectiveRoles(assigned)', 'sync', 1042),
        (1, 6, 846, '9 granted = grantedIn(appId, assigned)', 'sync', 1042),
        (1, 7, 906, '10 bound = boundTo(appId, grantedIds)', 'sync', 1042),
        (1, 0, 992, 'IdentityData.Current', 'reply'),
    ]
    sequence_diagram(
        'sequence-ddd-auth-me',
        'GET /auth/me DDD 顺序图',
        '应用服务经领域仓储端口分批加载上下文，授权计算与权限码裁决交由 AuthorizationSnapshot 与 ProtectedResource 承担',
        2084,
        1060,
        participants,
        positions,
        bars,
        messages,
        fragments,
        verify_sources=[
            ('DddApplicationIdentityService', MVC / 'service/ddd/application/identity/DddApplicationIdentityService.java', ['current()', 'roleContext()', 'snapshot()']),
            ('AuthorizationSnapshot', MVC / 'service/ddd/domain/model/AuthorizationSnapshot.java', ['effectiveRoles()', 'grantedIn()']),
        ],
    )


def rich_diagram():
    """图 9：响应式满血模型类图（修正 MysqlIdentityRepository 字段名为实际源码 client）。"""
    domain = REACTIVE / 'domain'
    specs = {
        'RichApplication': (
            (520, 350, 405, 228),
            '«Aggregate Root»',
            domain / 'RichApplication.java',
            (),
            (
                '+ current(user, code): Mono<Current>',
                '+ permitted(user, code, key): Mono<Boolean>',
                '+ apiPermission(user, code, opId): Mono<Boolean>',
                '+ menu(user, code): Mono<List<Menu>>',
                '+ readDepartmentPage(query): Mono<DepartmentPage>',
            ),
        ),
        'RichRoleGraph': (
            (65, 380, 345, 190),
            '«Aggregate Root»',
            domain / 'RichRoleGraph.java',
            (),
            (
                '+ access(userId, scope): Mono<Access>',
                '- loadNext(traversal): Mono<Traversal>',
            ),
        ),
        'IdentityRepository': (
            (1035, 362, 385, 206),
            '«interface»',
            domain / 'IdentityRepository.java',
            (),
            (
                '+ account(id): Mono<AccountRow>',
                '+ application(code): Mono<Application>',
                '+ assigned(userId): Flux<SignedLink>',
                '+ inheritance(seniorIds): Flux<Edge>',
            ),
        ),
        'RichAccount': (
            (520, 118, 405, 174),
            '«Aggregate Root»',
            domain / 'RichAccount.java',
            ('- clock: Clock',),
            (
                '+ authenticate(id, version): Mono<Principal>',
                '- trustedPrincipal(row): Mono<Principal>',
            ),
        ),
        'Integrity': (
            (85, 122, 305, 172),
            '«interface»',
            domain / 'Integrity.java',
            (),
            (
                '+ valid(signature, fields): boolean',
                '+ decrypt(value): String',
            ),
        ),
        'MysqlIdentityRepository': (
            (1030, 665, 395, 178),
            '',
            REACTIVE / 'infrastructure/MysqlIdentityRepository.java',
            ('- client: DatabaseClient',),
            (
                '+ account(id): Mono<AccountRow>',
                '+ application(code): Mono<Application>',
                '+ assigned(userId): Flux<SignedLink>',
            ),
        ),
    }
    edges = [
        ('RichAccount', 'Integrity', [(520, 198), (390, 198)], 'association', ('integrity', '1', 442, 174, 442, 204)),
        ('RichRoleGraph', 'Integrity', [(238, 380), (238, 294)], 'association', ('integrity', '1', 194, 326, 260, 326)),
        ('RichApplication', 'RichRoleGraph', [(520, 464), (410, 464)], 'association', ('graph', '1', 456, 440, 456, 470)),
        ('RichApplication', 'IdentityRepository', [(925, 464), (1035, 464)], 'association', ('repository', '1', 980, 440, 980, 470)),
        ('RichAccount', 'IdentityRepository', [(925, 224), (1228, 224), (1228, 368)], 'association', ('repository', '1', 1178, 336, 1250, 336)),
        ('RichRoleGraph', 'IdentityRepository', [(280, 570), (280, 618), (1150, 618), (1150, 562)], 'association', ('repository', '1', 1102, 582, 1172, 582)),
        ('MysqlIdentityRepository', 'IdentityRepository', [(1285, 665), (1285, 562)], 'realization'),
    ]
    class_diagram(
        'rich-model',
        '响应式满血模型类图（WebFlux + R2DBC）',
        '领域聚合直接持有 IdentityRepository 与 Integrity 端口，取消应用服务层，通过 Reactor 异步流自驱加载',
        1480,
        880,
        'RichApplication',
        specs,
        edges,
    )


def reactive_sequence():
    """图 10：GET /auth/me 响应式满血模型顺序图。"""
    participants = [
        ('obj: HTTP 客户端', False),
        ('auth: AuthenticationWebFilter', False),
        ('account: RichAccount', False),
        ('routes: IdentityRoutes', False),
        ('app: RichApplication', False),
        ('graph: RichRoleGraph', False),
        ('repo: IdentityRepository', False),
        (': ServerResponse', True),
    ]
    positions = [122, 370, 618, 866, 1114, 1362, 1610, 1858]
    bars = {
        0: [(200, 1020)],
        1: [(218, 1008)],
        2: [(274, 362)],
        3: [(422, 916)],
        4: [(464, 830)],
        5: [(562, 810)],
        6: [(318, 352), (512, 546), (596, 622), (684, 720), (776, 802)],
        7: [(868, 904)],
    }
    fragments = [
        {
            'kind': 'alt',
            'guard': '[认证通过]',
            'box': (28, 376, 1900, 620),
            'tag_w': 68,
            'guard_x': 144,
            'divider': 938,
            'else_guard': '[认证失败]',
            'else_x': 144,
        },
        {
            'kind': 'loop',
            'guard': '[仍有待展开的启用角色层]',
            'box': (1262, 636, 512, 108),
            'tag_w': 74,
            'guard_x': 1380,
        },
    ]
    messages = [
        (0, 1, 218, '1 GET /auth/me', 'sync'),
        (1, 2, 274, '2 authenticate(id, cv)', 'sync'),
        (2, 6, 318, '3 row = account(id)', 'sync', 990),
        (1, 3, 422, '4 分发已认证请求', 'sync', 500),
        (3, 4, 464, '5 current(user, code)', 'sync'),
        (4, 6, 512, '6 app = application(code)', 'sync'),
        (4, 5, 562, '7 access(userId, app)', 'sync'),
        (5, 6, 596, '8 links = assigned(userId)', 'sync'),
        (5, 6, 684, '9 edges = inheritance(frontier)', 'sync'),
        (5, 6, 776, '10 grants(roleIds, appId)', 'sync'),
        (3, 7, 868, '11 ServerResponse.ok()', 'sync', 1485),
        (3, 0, 912, 'HTTP 200：身份、角色和权限', 'reply', 734),
        (1, 0, 982, 'HTTP 401：UNAUTHORIZED', 'reply'),
    ]
    sequence_diagram(
        'reactive-auth-me-sequence',
        'GET /auth/me 响应式满血模型顺序图',
        '编号表示订阅后的逻辑调用顺序；长执行条表示异步流逻辑范围，等待 R2DBC I/O 时不占住调用线程',
        1990,
        1068,
        participants,
        positions,
        bars,
        messages,
        fragments,
        verify_sources=[
            ('IdentityRoutes', REACTIVE / 'api/IdentityRoutes.java', ['principal()', 'ok()']),
            ('RichAccount', REACTIVE / 'domain/RichAccount.java', ['authenticate()']),
            ('RichApplication', REACTIVE / 'domain/RichApplication.java', ['current()']),
            ('RichRoleGraph', REACTIVE / 'domain/RichRoleGraph.java', ['access()', 'loadNext()']),
            ('IdentityRepository', REACTIVE / 'domain/IdentityRepository.java', ['account()', 'application()', 'assigned()', 'inheritance()', 'grants()']),
        ],
    )


if __name__ == '__main__':
    topology_diagram()
    package_architecture_diagram()
    domain_model_ddd_diagram()
    duty_diagram()
    structured_auth_me_class_diagram()
    structured_auth_me_sequence_diagram()
    ddd_auth_me_class_diagram()
    ddd_auth_me_sequence_diagram()
    rich_diagram()
    reactive_sequence()
    print('OK: generated 10 diagrams (PNG + SVG) with full geometry and source checks.')
