"""Packs a directory twice in different ways and compares the checksums of archive and content: python3 content.py <directory>"""
import hashlib
import os
import sys
import tempfile
import time
import zipfile


def files(directory):
    for root, directories, names in os.walk(directory):
        directories[:] = [d for d in directories if not d.startswith('.')]
        yield from (os.path.join(root, n) for n in names if not n.startswith('.'))


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def content(directory):
    lines = []
    for file in files(directory):
        with open(file, 'rb') as source:
            lines.append(os.path.relpath(file, directory).replace(os.sep, '/') + ' ' + sha256(source.read()))
    return sha256('\n'.join(sorted(lines)).encode())


directory = sys.argv[1]
with tempfile.TemporaryDirectory() as work:
    for level in (6, 9):
        archive = os.path.join(work, f'{level}.zip')
        with zipfile.ZipFile(archive, 'w', zipfile.ZIP_DEFLATED, compresslevel=level, strict_timestamps=False) as target:
            for file in files(directory):
                target.write(file, os.path.relpath(file, directory))
        with open(archive, 'rb') as source:
            print(f'level {level}: archive {sha256(source.read())[:12]}', end=', ')
        zipfile.ZipFile(archive).extractall(os.path.join(work, str(level)))
        print(f'content {content(os.path.join(work, str(level)))[:12]}')
begin = time.time()
content(directory)
print(f'content of {sum(1 for _ in files(directory))} files in {time.time() - begin:.2f} s')
