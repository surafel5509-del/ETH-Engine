#!/usr/bin/env python3
"""Print ::error:: annotations for every failing/erroring test in JUnit XML reports."""
import glob
import html
import re
import sys

roots = sys.argv[1:] or ['app/build/test-results', 'core/build/test-results']
files = []
for root in roots:
    files += glob.glob(root + '/**/TEST-*.xml', recursive=True)

if not files:
    print('::notice::no JUnit XML reports found')
    sys.exit(0)

for path in files:
    try:
        data = open(path, encoding='utf-8', errors='ignore').read()
    except OSError:
        continue
    for kind, msg in re.findall(r'<(failure|error)[^>]*message="([^"]*)"', data)[:6]:
        msg = html.unescape(msg).replace('%', '%25').replace('\r', ' ').replace('\n', ' | ')[:900]
        print(f'::error::{path.split("/")[-1]} {kind}: {msg}')
    body = data[re.search(r'<(failure|error)', data).start():] if re.search(r'<(failure|error)', data) else ''
    frames = re.findall(r'at [a-zA-Z_$][\w.$]*\([\w .:]+\)', body)[:5]
    for f in frames:
        print('::error::' + html.unescape(f).replace('%', '%25')[:300])
