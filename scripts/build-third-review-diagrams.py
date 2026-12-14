"""从实际源码重建第三轮 UML 类图、顺序图与拓扑。运行 python scripts/build-third-review-diagrams.py。"""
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
LINE = '#405d79'
ACCENT = '#e7f2ff'
PAPER = '#f5f8fc'


class Figure:
    """单一几何模型同时生成 SVG 和 PNG。"""

    def __init__(self, width, height, title, subtitle):
        self.width, self.height = width, height
        self.image = Image.new('RGB', (width, height), 'white')
        self.draw = ImageDraw.Draw(self.image)
        self.svg = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}">',
                    f'<rect width="{width}" height="{height}" fill="white"/>']
        self.text(width / 2, 22, title, 33, center=True, bold=True)
        self.text(width / 2, 73, subtitle, 18, center=True)

    def text(self, x, y, text, size=18, *, center=False, bold=False, limit=None):
        filename = 'msyhbd.ttc' if bold else 'msyh.ttc'
        font_path = FONT_DIR / filename
        if not font_path.exists():
            font_path = Path('/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc')
        font = ImageFont.truetype(str(font_path), size)
        while limit and self.draw.textlength(text, font=font) > limit and size > 13:
            size -= 1
            font = ImageFont.truetype(str(font_path), size)
        assert not limit or self.draw.textlength(text, font=font) <= limit, text
        self.draw.text((x, y), text, font=font, fill=INK, anchor='mt' if center else 'lt')
        self.svg.append(f'<text x="{x}" y="{y+size}" fill="{INK}" font-family="Microsoft YaHei, Noto Sans CJK SC, sans-serif" font-size="{size}" font-weight="{700 if bold else 400}" text-anchor="{"middle" if center else "start"}">{html.escape(text)}</text>')

    def rect(self, box, fill='white'):
        x, y, width, height = box
        self.draw.rectangle((x, y, x + width, y + height), fill=fill, outline=LINE, width=2)
        self.svg.append(f'<rect x="{x}" y="{y}" width="{width}" height="{height}" fill="{fill or "none"}" stroke="{LINE}" stroke-width="2"/>')

    def line(self, points, dashed=False):
        if dashed:
            for start, end in pairwise(points):
                length = math.dist(start, end)
                for offset in range(0, math.ceil(length), 16):
                    section = [tuple(a + (b-a) * min(t/length, 1) for a, b in zip(start, end))
                               for t in (offset, offset + 8)]
                    self.draw.line(section, fill=LINE, width=2)
        else:
            self.draw.line(points, fill=LINE, width=2)
        dash = ' stroke-dasharray="8 8"' if dashed else ''
        coords = ' '.join(f'{x},{y}' for x, y in points)
        self.svg.append(f'<polyline points="{coords}" fill="none" stroke="{LINE}" stroke-width="2"{dash}/>')

    def arrow(self, points, kind='association'):
        self.line(points, kind in {'dependency', 'realization', 'reply'})
        a, b = points[-2:]
        angle = math.atan2(b[1]-a[1], b[0]-a[0])
        distance = 17 if kind == 'realization' else 12
        sides = [(b[0]-distance*math.cos(angle+d), b[1]-distance*math.sin(angle+d)) for d in (-.46, .46)]
        if kind in {'realization', 'sync'}:
            color = 'white' if kind == 'realization' else LINE
            triangle = (b, *sides)
            self.draw.polygon(triangle, fill=color, outline=LINE)
            coords = ' '.join(f'{x},{y}' for x, y in triangle)
            self.svg.append(f'<polygon points="{coords}" fill="{color}" stroke="{LINE}"/>')
        else:
            self.line([sides[0], b, sides[1]])

    def save(self, name):
        OUT.mkdir(parents=True, exist_ok=True)
        self.image.save(OUT / f'{name}.png', optimize=True)
        (OUT / f'{name}.svg').write_text('\n'.join([*self.svg, '</svg>']), encoding='utf-8')


def overlap(first, second):
    a, b, w, h = first
    x, y, v, k = second
    return max(a, x) < min(a+w, x+v) and max(b, y) < min(b+h, y+k)


def validate_edges(nodes, edges):
    """校验框体和直角连线，允许线段在边界上的实际连接端点。"""
    for first, second in combinations(nodes.values(), 2):
        assert not overlap(first, second), (first, second)
    for source, target, points, *_ in edges:
        for a, b in pairwise(points):
            assert a != b and (a[0] == b[0] or a[1] == b[1]), points
            for name, (x, y, w, h) in nodes.items():
                if name in (source, target):
                    continue
                horizontal = a[1] == b[1] and y < a[1] < y+h and max(min(a[0], b[0]), x) < min(max(a[0], b[0]), x+w)
                vertical = a[0] == b[0] and x < a[0] < x+w and max(min(a[1], b[1]), y) < min(max(a[1], b[1]), y+h)
                assert not (horizontal or vertical), (source, target, name)


def source_exists(name, file, methods):
    text = file.read_text(encoding='utf-8')
    assert re.search(r'\b(?:class|interface|record)\s+' + name + r'\b', text), name
    for method in methods:
        ident = method.lstrip('+ -').split('(')[0]
        assert re.search(r'\b' + ident + r'\s*\(', text), (name, ident)


def class_diagram(name, title, subtitle, width, height, center, definitions, edges):
    nodes = {label: fields[0] for label, fields in definitions.items()}
    validate_edges(nodes, edges)
    x, y, w, h = nodes[center]
    assert abs(x + w/2 - width/2) < width*.09 and abs(y + h/2 - height/2) < height*.12
    fig = Figure(width, height, title, subtitle)
    for source, target, points, kind, *label in edges:
        fig.arrow(points, kind)
        if label:
            role, count, x, y, other_x, other_y = label[0]
            fig.text(x, y, role, 15, center=True)
            fig.text(other_x, other_y, count, 15, center=True)
    for label, (box, stereotype, file, attributes, methods) in definitions.items():
        source_exists(label, file, methods)
        x, y, w, h = box
        fig.rect(box, ACCENT if label == center else PAPER)
        if stereotype:
            fig.text(x+w/2, y+8, stereotype, 15, center=True)
        fig.text(x+w/2, y+28 if stereotype else y+16, label, 22, center=True, bold=True, limit=w-24)
        fig.line([(x, y+60), (x+w, y+60)])
        split = y + 74 + max(1, len(attributes))*21
        fig.line([(x, split), (x+w, split)])
        for i, line in enumerate(attributes or ('—',)):
            fig.text(x+14, y+69+i*21, line, 16, limit=w-28)
        for i, line in enumerate(methods):
            assert split+27+i*23 < y+h, (label, line)
            fig.text(x+14, split+10+i*23, line, 17, limit=w-28)
    fig.save(name)


def duty_diagram():
    domain = MVC / 'service/ddd/domain/model'
    specs = {
        'DutyService': ((455, 364, 370, 188), '', MVC/'service/rbac/DutyService.java', (),
                        ('+ create(input): View', '+ validate(): void', '- strategy(view): AssignmentConstraint')),
        'AssignmentConstraint': ((914, 345, 316, 204), '«interface»', domain/'AssignmentConstraint.java', (),
                                 ('+ kind(): String', '+ accepts(rule): boolean', '+ validate(rule, snapshot): void')),
        'ConstraintSet': ((45, 371, 330, 180), '«Read Model»', domain/'ConstraintSet.java', (),
                          ('+ maximum(scope, members): long', '+ inspect(scope, check): void')),
        'Cardinality': ((900, 125, 320, 154), '«Domain Policy»', domain/'Cardinality.java', (), ('+ validate(rule, snapshot): void',)),
        'SeparationOfDuty': ((930, 665, 300, 155), '«Domain Policy»', domain/'SeparationOfDuty.java', (), ('+ validate(rule, snapshot): void',)),
        'Prerequisite': ((545, 665, 300, 155), '«Domain Policy»', domain/'Prerequisite.java', (), ('+ validate(rule, snapshot): void',)),
    }
    edges = [
        ('DutyService','ConstraintSet',[(455,450),(375,450)],'dependency'),
        ('DutyService','AssignmentConstraint',[(825,440),(914,440)],'association',('strategies','1..*',869,412,889,449)),
        ('Cardinality','AssignmentConstraint',[(1050,279),(1050,345)],'realization'),
        ('SeparationOfDuty','AssignmentConstraint',[(1080,665),(1080,549)],'realization'),
        ('Prerequisite','AssignmentConstraint',[(755,665),(755,596),(953,596),(953,549)],'realization'),
    ]
    class_diagram('rbac2-policies','RBAC2 职责约束策略','共用事务快照，三种策略各自实现规则',1280,856,'DutyService',specs,edges)


def rich_diagram():
    domain = REACTIVE/'domain'
    specs = {
        'RichApplication': ((514, 354, 395, 216), '«Aggregate Root»', domain/'RichApplication.java', (),
                            ('+ current(user, code): Mono<Current>', '+ permitted(user, code, key): Mono<Boolean>', '+ menu(user, code): Mono<List<Menu>>', '+ readDepartmentPage(query): Mono<DepartmentPage>')),
        'RichRoleGraph': ((68, 380, 340, 190), '«Aggregate Root»', domain/'RichRoleGraph.java', (),
                          ('+ access(userId, scope): Mono<Access>', '- loadNext(traversal): Mono<Traversal>')),
        'IdentityRepository': ((1020, 369, 390, 190), '«interface»', domain/'IdentityRepository.java', (),
                                ('+ account(id): Mono<AccountRow>', '+ application(code): Mono<Application>', '+ assigned(userId): Flux<SignedLink>')),
        'RichAccount': ((512, 120, 400, 170), '«Aggregate Root»', domain/'RichAccount.java', ('- clock: Clock',),
                       ('+ authenticate(id, version): Mono<Principal>', '- trustedPrincipal(row): Mono<Principal>')),
        'Integrity': ((96, 125, 285, 175), '«interface»', domain/'Integrity.java', (),
                      ('+ valid(signature, fields): boolean', '+ decrypt(value): String')),
        'MysqlIdentityRepository': ((1010, 660, 395, 178), '', REACTIVE/'infrastructure/MysqlIdentityRepository.java', ('- database: DatabaseClient',),
                                    ('+ account(id): Mono<AccountRow>', '+ application(code): Mono<Application>')),
    }
    edges = [
        ('RichAccount','Integrity',[(512,194),(381,194)],'association',('integrity','1',430,164,407,202)),
        ('RichRoleGraph','Integrity',[(236,380),(236,300)],'association',('integrity','1',181,320,255,316)),
        ('RichApplication','RichRoleGraph',[(514,455),(408,455)],'association',('graph','1',458,425,439,464)),
        ('RichApplication','IdentityRepository',[(909,455),(1020,455)],'association',('repository','1',965,425,994,464)),
        ('RichAccount','IdentityRepository',[(912,225),(1230,225),(1230,369)],'association',('repository','1',1170,342,1250,342)),
        ('RichRoleGraph','IdentityRepository',[(300,570),(300,615),(1180,615),(1180,559)],'association',('repository','1',1110,573,1200,575)),
        ('MysqlIdentityRepository','IdentityRepository',[(1300,660),(1300,559)],'realization'),
    ]
    class_diagram('rich-model','响应式满血模型类图','三个领域对象协作，领域通过端口自行获取状态',1460,872,'RichApplication',specs,edges)


def reactive_sequence():
    for name, file, actions in [
        ('IdentityRoutes', REACTIVE/'api/IdentityRoutes.java', ['principal()', 'ok()']),
        ('RichAccount', REACTIVE/'domain/RichAccount.java', ['authenticate()']),
        ('RichApplication', REACTIVE/'domain/RichApplication.java', ['current()']),
        ('RichRoleGraph', REACTIVE/'domain/RichRoleGraph.java', ['access()', 'loadNext()']),
        ('IdentityRepository', REACTIVE/'domain/IdentityRepository.java', ['account()', 'application()', 'assigned()', 'inheritance()', 'grants()']),
    ]:
        source_exists(name, file, actions)
    fig = Figure(1990, 1078, 'GET /auth/me 响应式顺序图', '编号表示订阅后的逻辑调用顺序；长执行条表示逻辑范围，等待 I/O 时不占住调用线程')
    names = ('obj: HTTP 客户端', 'auth: AuthenticationWebFilter', 'account: RichAccount', 'routes: IdentityRoutes',
             'app: RichApplication', 'graph: RichRoleGraph', 'repo: IdentityRepository', ': ServerResponse')
    positions = [122, 370, 618, 866, 1114, 1362, 1610, 1858]
    for i, (name, x) in enumerate(zip(names, positions)):
        fig.rect((x-112, 118, 224, 67), PAPER)
        if i == 7:
            fig.text(x, 127, '«MetaClass»', 14, center=True)
        fig.text(x, 149 if i == 7 else 142, name, 16, center=True, bold=True, limit=214)
        fig.line([(x,185),(x,1034)], dashed=True)
    # 分支边界绘制在激活条与消息下方。认证外层执行条覆盖完整 alt；失败消息由过滤器直接回复客户端。
    fig.rect((73, 379, 1836, 632), fill=None)
    fig.text(903, 388, 'alt [认证通过]', 16, bold=True)
    fig.line([(73, 947), (1909, 947)], dashed=True)
    fig.text(140, 953, '[认证失败]', 15)
    fig.rect((1326, 633, 452, 112), fill=None)
    fig.text(1382, 640, 'loop [仍有待展开的启用角色层]', 15, bold=True)
    bars = {0: [(207,1028)], 1: [(223,1018)], 2: [(279,369)], 3: [(425,926)],
            4: [(467,833)],5:[(565,812)],6:[(323,357),(514,548),(598,624),(688,724),(779,806)],7:[(874,912)]}
    for participant, intervals in bars.items():
        assert not any(max(a,c) <= min(b,d) for (a,b),(c,d) in combinations(intervals,2))
        for top,bottom in intervals:
            fig.rect((positions[participant]-7, top, 14, bottom-top), ACCENT)
    assert 633 < 688 < 724 < 745 and 624 < 633 < 745 < 770
    messages = [
        (0,1,223,'1 GET /auth/me','sync'), (1,2,279,'2 authenticate(id, cv)','sync'),
        (2,6,323,'3 row = account(id)','sync'), (1,3,425,'4 分发已认证请求','sync'),
        (3,4,467,'5 current(user, code)','sync'), (4,6,514,'6 app = application(code)','sync'),
        (4,5,565,'7 access(userId, app)','sync'), (5,6,598,'8 links = assigned(userId)','sync'),
        (5,6,688,'9 edges = inheritance(frontier)','sync'), (5,6,779,'10 grants(roleIds, appId)','sync'),
        (3,7,874,'11 ServerResponse.ok()','sync'), (3,0,925,'HTTP 200：身份、角色和权限','reply'),
        (1,0,995,'HTTP 401：UNAUTHORIZED','reply'),
    ]
    for a,b,y,text,kind in messages:
        assert any(top<=y<=bottom for top,bottom in bars[a]), text
        assert any((top==y if kind=='sync' else top<=y<=bottom) for top,bottom in bars[b]), text
        side = 7 if a < b else -7
        x, target = positions[a]+side, positions[b]-side
        fig.arrow([(x,y),(target,y)],kind)
        label_x = {323: 990, 874: 1485, 425: 500, 925: 734}.get(y, (x+target)/2)
        fig.text(label_x,y-25,text,17,center=True,limit=abs(x-target)-18)
    fig.save('reactive-auth-me-sequence')


def topology():
    fig = Figure(1420, 650, '第三轮包与部署关系', '前端从同一入口访问业务 API；权限系统和课程系统共享应用网络')
    boxes = {'browser':(63,190,255,85),'nginx':(416,190,275,85),'mvc':(795,137,260,94),
             'reactive':(795,305,260,94),'mysql':(1130,212,235,94),'mongo':(520,476,238,78),'redis':(835,476,238,78)}
    labels = {'browser':('浏览器 / 两套 Vue','权限台账、原控制台'),'nginx':('rbac-frontend','Nginx 同源分流'),
              'mvc':('rbac-backend','controller → service → JPA'),'reactive':('rbac-reactive','api → domain → R2DBC'),
              'mysql':('共享 MySQL','14 表 / 17 个外键'),'mongo':('rbac-mongo','请求事件'),'redis':('rbac-redis','五类 MVC 查询缓存')}
    edges = [('browser','nginx',[(318,231),(416,231)]),('nginx','mvc',[(691,211),(757,211),(757,182),(795,182)]),
             ('nginx','reactive',[(691,255),(739,255),(739,350),(795,350)]),
             ('mvc','mysql',[(1055,178),(1094,178),(1094,242),(1130,242)]),
             ('reactive','mysql',[(1055,350),(1094,350),(1094,282),(1130,282)]),
             ('mvc','mongo',[(828,231),(828,434),(640,434),(640,476)]),
             ('mvc','redis',[(900,231),(900,270),(1080,270),(1080,437),(954,437),(954,476)])]
    # MVC 至数据服务的两条线绕开中部响应式服务。
    edges[-2] = ('mvc','mongo',[(810,231),(810,263),(776,263),(776,434),(640,434),(640,476)])
    validate_edges(boxes, edges)
    for _,_,points in edges:
        fig.arrow(points)
    for key, box in boxes.items():
        x,y,w,h = box
        fig.rect(box, ACCENT if key in {'mvc','reactive'} else PAPER)
        fig.text(x+w/2,y+13,labels[key][0],22,center=True,bold=True,limit=w-20)
        fig.text(x+w/2,y+48,labels[key][1],17,center=True,limit=w-20)
    fig.text(710,593,'MongoDB 与 Redis 位于内部 overlay；MySQL 由共享应用网络提供。',17,center=True)
    fig.save('packages-and-deployment')


if __name__ == '__main__':
    duty_diagram()
    rich_diagram()
    reactive_sequence()
    topology()
