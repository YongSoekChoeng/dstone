#!/bin/bash
# History/ 아래 지난 달 대화이력을 월 단위 zip으로 묶는다.
#   History/20261015/*.md  →  History/202610.zip (안에는 20261015/xxx.md 그대로)
# GitHub는 100MB가 넘는 파일을 받지 않는다. 45MB를 넘으면 202610-2.zip, 202610-3.zip으로 이어 담는다.
# 이번 달 폴더는 그대로 둔다. zip이 이미 있으면 빠진 파일만 더한다(다시 돌려도 안전).
# zip에 다 들어간 것을 확인한 폴더만 지운다.
# 사용법: archive-history.sh <History 폴더>

HISTORY_DIR="${1:-$(dirname "$(dirname "$(dirname "$0")")")/History}"
[ -d "$HISTORY_DIR" ] || exit 0

python3 - "$HISTORY_DIR" "$(date +%Y%m)" << 'PYEOF'
import os, re, sys, shutil, zipfile

history_dir = sys.argv[1]
this_month = sys.argv[2]
MAX_BYTES = 45 * 1024 * 1024


def part_path(month, no):
    return os.path.join(history_dir, month + ('' if no == 1 else '-' + str(no)) + '.zip')


def parts_of(month):
    """이 달의 zip을 번호 순서로 돌려준다"""
    paths = []
    while os.path.exists(part_path(month, len(paths) + 1)):
        paths.append(part_path(month, len(paths) + 1))
    return paths


def names_in(paths):
    names = set()
    for path in paths:
        with zipfile.ZipFile(path) as zf:
            names.update(zf.namelist())
    return names


# 지난 달 일자 폴더를 월별로 모은다
months = {}
for name in sorted(os.listdir(history_dir)):
    path = os.path.join(history_dir, name)
    if os.path.isdir(path) and re.fullmatch(r'\d{8}', name) and name[:6] < this_month:
        months.setdefault(name[:6], []).append(name)

for month, days in sorted(months.items()):
    have = names_in(parts_of(month))
    todo = []
    for day in days:
        day_path = os.path.join(history_dir, day)
        for fname in sorted(os.listdir(day_path)):
            fpath = os.path.join(day_path, fname)
            if os.path.isfile(fpath) and day + '/' + fname not in have:
                todo.append((fpath, day + '/' + fname))

    # 마지막 zip에 이어 담고, 상한을 넘으면 다음 번호의 zip으로 넘어간다
    no = max(1, len(parts_of(month)))
    while todo:
        path = part_path(month, no)
        if not os.path.exists(path) or os.path.getsize(path) < MAX_BYTES:
            with zipfile.ZipFile(path, 'a', zipfile.ZIP_DEFLATED) as zf:
                while todo and zf.fp.tell() < MAX_BYTES:
                    fpath, arc = todo.pop(0)
                    zf.write(fpath, arc)
        no += 1

    # zip을 다시 열어 확인한 뒤 폴더 삭제
    paths = parts_of(month)
    broken = []
    for path in paths:
        with zipfile.ZipFile(path) as zf:
            if zf.testzip() is not None:
                broken.append(path)
    if broken:
        print('[History] zip 손상, 폴더 유지: ' + ', '.join(broken), file=sys.stderr)
        continue
    have = names_in(paths)
    for day in days:
        day_path = os.path.join(history_dir, day)
        files = [f for f in os.listdir(day_path) if os.path.isfile(os.path.join(day_path, f))]
        if all((day + '/' + f) in have for f in files):
            shutil.rmtree(day_path)
    print('[History] 보관 완료: ' + ', '.join(paths), file=sys.stderr)
PYEOF
