"""Container PID 1 only. Never invoke a submitted program on the control host."""
import hashlib
import io
import json
import os
from pathlib import Path
import resource
import selectors
import signal
import stat
import subprocess
import sys
import time
import zipfile

MIB = 1024 * 1024
MAX_FILES = 4096
ROOT = Path('/work')


def name_ok(name):
    parts = name.split('/')
    return (0 < len(name) <= 300 and len(parts) <= 16 and ':' not in name and
            '\\' not in name and not any(ord(x) < 32 for x in name) and
            all(x.strip() and x not in ('.', '..') and not x.startswith('.forge-') for x in parts))


def unpack(blob, root):
    total = 0
    with zipfile.ZipFile(io.BytesIO(blob)) as z:
        if len(z.infolist()) > MAX_FILES:
            raise ValueError('Too many entries')
        for info in z.infolist():
            if not name_ok(info.filename.rstrip('/')) or stat.S_ISLNK(info.external_attr >> 16):
                raise ValueError('Unsafe entry')
            if info.is_dir():
                continue
            if info.file_size > 25*MIB:
                raise ValueError('File too large')
            target = root / info.filename
            target.parent.mkdir(parents=True, exist_ok=True)
            with z.open(info) as source, target.open('xb') as dest:
                while block := source.read(65536):
                    total += len(block)
                    if total > 64*MIB:
                        raise ValueError('Workspace too large')
                    dest.write(block)


def inventory(root):
    result = {}
    total = 0
    for base, dirs, files in os.walk(root, followlinks=False):
        if len(Path(base).relative_to(root).parts) > 16:
            raise ValueError('Directory too deep')
        for name in files:
            path = Path(base)/name
            rel = path.relative_to(root).as_posix()
            meta = path.lstat()
            if not stat.S_ISREG(meta.st_mode) or meta.st_nlink != 1 or not name_ok(rel):
                raise ValueError('Unsupported output path')
            total += meta.st_size
            if len(result) >= MAX_FILES or total > 64*MIB or meta.st_size > 25*MIB:
                raise ValueError('Output quota exceeded')
            with path.open('rb') as f:
                result[rel] = hashlib.file_digest(f, 'sha256').hexdigest()
    return result


def event(**data):
    print(json.dumps(data,ensure_ascii=True), flush=True)


def limits():
    resource.setrlimit(resource.RLIMIT_CPU, (50,55))
    resource.setrlimit(resource.RLIMIT_FSIZE, (25*MIB,25*MIB))
    resource.setrlimit(resource.RLIMIT_NOFILE, (256,256))
    resource.setrlimit(resource.RLIMIT_CORE, (0,0))
    os.setgroups([])
    os.setgid(65534)
    os.setuid(65534)


def main():
    if os.getpid()!=1 or os.geteuid()!=0 or not ROOT.is_mount():
        raise SystemExit('Requires isolated container PID 1 and private /work mount')
    header = json.loads(sys.stdin.buffer.readline(65537))
    cmd = header['command']
    if not isinstance(cmd,str) or not 0<len(cmd)<=12000:
        raise ValueError('Invalid command')
    unpack(sys.stdin.buffer.read(68*MIB), ROOT)
    before = inventory(ROOT)
    for base, dirs, files in os.walk(ROOT):
        os.chown(base,65534,65534)
        for f in files:
            os.chown(Path(base)/f,65534,65534)
    env = dict(PATH='/work/.venv/bin:/usr/local/bin:/usr/bin:/bin',HOME='/tmp',
               LANG='C.UTF-8',PYTHONDONTWRITEBYTECODE='1',PIP_NO_INDEX='1',
               npm_config_offline='true',GIT_TERMINAL_PROMPT='0')
    process = subprocess.Popen(['/bin/sh','-c',cmd], cwd=ROOT, env=env, preexec_fn=limits,
                               start_new_session=True, stdin=subprocess.PIPE,stdout=subprocess.PIPE,
                               stderr=subprocess.PIPE,close_fds=True)
    deadline = time.monotonic()+min(90,max(1,int(header['timeout'])))
    remaining = 48000
    drain = selectors.DefaultSelector()
    drain.register(process.stdout,selectors.EVENT_READ,'stdout')
    drain.register(process.stderr,selectors.EVENT_READ,'stderr')
    data = memoryview(header.get('stdin','').encode())
    if data:
        drain.register(process.stdin,selectors.EVENT_WRITE,'stdin')
    else:
        process.stdin.close()
    timeout = False
    while process.poll() is None or drain.get_map():
        if time.monotonic()>=deadline:
            timeout=True
            process.kill()
            break
        for key,_ in drain.select(.1):
            if key.data=='stdin':
                try:
                    data=data[os.write(key.fd,data[:4096]):]
                except BrokenPipeError:
                    data=b''
                if not data:
                    drain.unregister(key.fd)
                    process.stdin.close()
                continue
            block=os.read(key.fd,4096)
            if not block:
                drain.unregister(key.fd)
            elif remaining>0:
                event(stream=key.data,text=block[:remaining].decode(errors='replace'))
                remaining=max(0,remaining-len(block))
    code=process.wait()
    # Kill reparented descendants inside this private PID namespace before reading output.
    for _ in range(10):
        children=[int(n) for n in os.listdir('/proc') if n.isdigit() and int(n)>1]
        if not children:
            break
        for pid in children:
            try:
                os.kill(pid,signal.SIGKILL)
            except ProcessLookupError:
                pass
        time.sleep(.02)
        try:
            while os.waitpid(-1,os.WNOHANG)[0]:
                pass
        except ChildProcessError:
            pass
    else:
        raise RuntimeError('Unable to quiesce task')
    after=inventory(ROOT)
    changes=[('D ' if k not in after else 'A ' if k not in before else 'M ')+k
             for k in sorted(set(before)|set(after)) if before.get(k)!=after.get(k)]
    output=io.BytesIO()
    with zipfile.ZipFile(output,'w',zipfile.ZIP_DEFLATED,compresslevel=2) as z:
        for path in after:
            z.write(ROOT/path,path)
    event(exit=code,timedOut=timeout,truncated=remaining==0,count=len(changes),
          changes=changes[:20],size=output.tell())
    sys.stdout.buffer.write(output.getbuffer())


if __name__=='__main__':
    main()
