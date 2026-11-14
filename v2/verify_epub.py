"""Check archive integrity and offline publication resources without rewriting the book."""
from pathlib import Path
import collections
import hashlib
import json
import posixpath
import re
import sys
import urllib.parse
import xml.etree.ElementTree as ET
import zipfile

path = Path(sys.argv[1])
with zipfile.ZipFile(path) as archive:
    names = set(archive.namelist())
    first = archive.infolist()[0]
    assert first.filename == 'mimetype' and first.compress_type == zipfile.ZIP_STORED
    assert archive.read('mimetype') == b'application/epub+zip'
    assert archive.testzip() is None
    container = ET.fromstring(archive.read('META-INF/container.xml'))
    package_path = container.find('.//{*}rootfile').get('full-path')
    package = ET.fromstring(archive.read(package_path))
    manifest = package.findall('.//{*}manifest/{*}item')
    by_id = {item.get('id'): item for item in manifest}
    missing = []
    remote_reader_references = []
    math_elements = 0
    documents = []
    fonts = []

    def reference(current, href):
        parsed = urllib.parse.urlsplit(href)
        if parsed.scheme or parsed.netloc:
            if parsed.hostname in ('localhost', '127.0.0.1'):
                remote_reader_references.append((current, href))
            return
        if not parsed.path:
            return
        target = posixpath.normpath(posixpath.join(posixpath.dirname(current), urllib.parse.unquote(parsed.path)))
        if target not in names:
            missing.append((current, href, target))

    for item in manifest:
        href = item.get('href')
        reference(package_path, href)
        member = posixpath.normpath(posixpath.join(posixpath.dirname(package_path), urllib.parse.unquote(urllib.parse.urlsplit(href).path)))
        if member not in names:
            continue
        media_type = item.get('media-type')
        if media_type in ('application/xhtml+xml', 'image/svg+xml', 'application/x-dtbncx+xml'):
            data = archive.read(member)
            root = ET.fromstring(data)
            if media_type == 'application/xhtml+xml':
                documents.append(member)
                math_elements += sum(element.tag.rsplit('}', 1)[-1] == 'math' for element in root.iter())
            for element in root.iter():
                for attribute, value in element.attrib.items():
                    if attribute.rsplit('}', 1)[-1] in ('href', 'src', 'poster', 'data'):
                        reference(member, value)
        if media_type == 'text/css':
            text = re.sub(r'/\*.*?\*/', '', archive.read(member).decode('utf-8'), flags=re.S)
            for match in re.finditer(r'''url\(\s*(["']?)(.*?)\1\s*\)''', text, flags=re.I):
                reference(member, match.group(2))
        if media_type.startswith('font/'):
            magic = archive.read(member)[:4]
            assert magic in (b'OTTO', b'\x00\x01\x00\x00', b'wOFF', b'wOF2', b'ttcf'), (member, magic)
            fonts.append(member)
    spine = package.findall('.//{*}spine/{*}itemref')
    for item in spine:
        assert item.get('idref') in by_id
    result = {
        'filename': path.name,
        'bytes': path.stat().st_size,
        'sha256': hashlib.sha256(path.read_bytes()).hexdigest(),
        'archive_entries': len(names),
        'manifest_items': len(manifest),
        'spine_documents': len(spine),
        'xhtml_documents': len(documents),
        'mathml_elements': math_elements,
        'embedded_fonts': len(fonts),
        'extensions': dict(collections.Counter(Path(name).suffix for name in names)),
        'missing_local_references': missing[:20],
        'missing_local_reference_count': len(missing),
        'reader_localhost_reference_count': len(remote_reader_references),
    }
    print(json.dumps(result, indent=2))
    report = Path(__file__).resolve().parents[1] / 'verification/app-v2-epub.json'
    report.write_text(json.dumps(result, indent=2))
    assert not missing, 'EPUB contains missing local resources'
    assert not remote_reader_references, 'EPUB still depends on the tablet reader'
