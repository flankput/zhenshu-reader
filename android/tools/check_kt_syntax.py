from pathlib import Path
import sys

p = Path(sys.argv[1])
s = p.read_text(encoding='utf-8-sig')
i = 0
stack = []
line = 1
while i < len(s):
    c = s[i]
    if c == '\n':
        line += 1
        i += 1
        continue
    if s.startswith('//', i):
        j = s.find('\n', i)
        i = len(s) if j < 0 else j
        continue
    if s.startswith('/*', i):
        j = s.find('*/', i + 2)
        if j < 0:
            raise SystemExit(f'unclosed comment at {line}')
        line += s[i:j+2].count('\n')
        i = j + 2
        continue
    if s.startswith('"""', i):
        j = s.find('"""', i + 3)
        if j < 0:
            raise SystemExit(f'unclosed raw string at {line}')
        line += s[i:j+3].count('\n')
        i = j + 3
        continue
    if c == '"':
        i += 1
        while i < len(s):
            if s[i] == '\\':
                i += 2
            elif s[i] == '"':
                i += 1
                break
            elif s[i] == '\n':
                raise SystemExit(f'newline in string at {line}')
            else:
                i += 1
        continue
    if c == "'":
        # Char literal (Kotlin has no single-quoted strings).
        i += 1
        while i < len(s):
            if s[i] == '\\':
                i += 2
            elif s[i] == "'":
                i += 1
                break
            else:
                i += 1
        continue
    if c in '({[':
        stack.append((c, line))
    elif c in ')}]':
        if not stack:
            raise SystemExit(f'extra {c} at {line}')
        opening, opening_line = stack.pop()
        if '({['.index(opening) != ')}]'.index(c):
            raise SystemExit(f'mismatch {opening} at {opening_line} closed by {c} at {line}')
    i += 1
if stack:
    raise SystemExit(f'unclosed delimiters: {stack[-10:]}')
print(f'{p}: delimiters balanced (lexer ignores strings/comments)')
