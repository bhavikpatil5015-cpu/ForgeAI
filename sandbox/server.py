"""Single-tenant control plane. Only fixed Docker argv are executed here."""
import hmac
import json
import os
import re
import subprocess
import threading
import time
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler

MIB = 1024*1024
jobs = {}
lock = threading.Lock()
IMAGE='forge-task:1'
DOCKER='/usr/bin/docker'


def command(job):
    return [DOCKER,'run','--rm','--pull=never','--runtime=runsc','--name','forge-'+job,
            '--network=none','--read-only','--cap-drop=ALL','--cap-add=SETUID','--cap-add=SETGID',
            '--cap-add=CHOWN','--cap-add=KILL','--cap-add=DAC_OVERRIDE','--security-opt=no-new-privileges',
            '--cpus=1','--memory=512m','--memory-swap=512m','--pids-limit=64',
            '--tmpfs=/work:rw,nosuid,nodev,exec,size=128m,mode=0700',
            '--tmpfs=/tmp:rw,nosuid,nodev,noexec,size=32m,mode=1777',
            '--log-driver=none','-i',IMAGE]


class Job:
    def __init__(self, key):
        self.key=key
        self.start=time.monotonic()
        self.status={'state':'starting','log':''}
        self.archive=None
        self.done=threading.Event()
        self.cancel=threading.Event()

    def stop(self):
        self.cancel.set()
        if not self.done.is_set():
            try:
                subprocess.run([DOCKER,'rm','-f','forge-'+self.key],timeout=6,
                               stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
            except (OSError,subprocess.TimeoutExpired):
                pass

    def execute(self, data):
        timer=threading.Timer(115,self.stop)
        timer.start()
        try:
            if self.cancel.is_set():
                return
            with subprocess.Popen(command(self.key),stdin=subprocess.PIPE,stdout=subprocess.PIPE,
                                  stderr=subprocess.DEVNULL) as proc:
                def feed():
                    try:
                        with proc.stdin:
                            proc.stdin.write(data)
                    except (BrokenPipeError,OSError):
                        pass
                threading.Thread(target=feed,daemon=True).start()
                if self.cancel.is_set():
                    self.stop()
                self.status['state']='running'
                while True:
                    item=json.loads(proc.stdout.readline(65536))
                    if 'exit' in item:
                        if not 0 < item['size'] <= 68*MIB:
                            raise ValueError()
                        blob=proc.stdout.read(item['size'])
                        if proc.wait(timeout=10)!=0 or len(blob)!=item['size']:
                            raise ValueError()
                        if not self.cancel.is_set():
                            self.archive=blob
                            self.status=dict(self.status,**item,state='finished')
                        break
                    self.status['log']=(self.status['log']+'['+item['stream']+'] '+item['text'])[:55000]
        except Exception:
            self.status['state']='failed'
        finally:
            timer.cancel()
            if self.cancel.is_set():
                self.status['state']='cancelled'
                self.archive=None
            self.done.set()


class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args):
        pass

    def setup(self):
        super().setup()
        self.connection.settimeout(25)

    def route(self):
        if not hmac.compare_digest(self.headers.get('Authorization','').encode(),self.server.auth):
            return self.send_error(401)
        match=re.fullmatch('/v1/jobs/([a-f0-9]{32})(/archive)?',self.path)
        if not match:
            return self.send_error(404)
        key,archive=match.groups()
        if self.command=='POST':
            try:
                size=int(self.headers.get('Content-Length','0'))
            except ValueError:
                size=0
            if archive or not 1<=size<=68*MIB:
                return self.send_error(413)
            with lock:
                if key in jobs or len(jobs)>=4 or any(not x.done.is_set() for x in jobs.values()):
                    return self.send_error(409)
                job=jobs[key]=Job(key)
            try:
                payload=self.rfile.read(size)
                if len(payload)!=size or job.cancel.is_set():
                    raise ValueError()
            except Exception:
                job.done.set()
                job.status['state']='failed'
                return self.send_error(400)
            threading.Thread(target=job.execute,args=(payload,),daemon=True).start()
        else:
            with lock:
                job=jobs.get(key)
            if not job:
                return self.send_error(404)
            if self.command=='DELETE':
                job.stop()
                job.archive=None
                job.status={'state':'cancelled','log':''}
        body=job.archive if archive else json.dumps(job.status).encode()
        if not body:
            return self.send_error(409)
        self.send_response(200)
        self.send_header('Cache-Control','no-store')
        self.send_header('Content-Type','application/zip' if archive else 'application/json')
        self.send_header('Content-Length',str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    do_GET=do_DELETE=do_POST=route


def reap():
    while True:
        time.sleep(10)
        with lock:
            for key,job in list(jobs.items()):
                if job.done.is_set() and time.monotonic()-job.start>300:
                    del jobs[key]


if __name__=='__main__':
    token=os.environ.pop('FORGE_WORKER_TOKEN')
    if len(token)<32:
        raise SystemExit('Supply a long random worker token')
    api=ThreadingHTTPServer(('127.0.0.1',8797),Handler)
    api.auth=('Bearer '+token).encode()
    threading.Thread(target=reap,daemon=True).start()
    api.serve_forever()
