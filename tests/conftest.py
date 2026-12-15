import socket
import threading
import time

import httpx
import pytest
import uvicorn

from deskgeist_server.demo import EMAIL, PASSWORD, demo_app


class Server:
    """A real server on a real port: the connectors have to reach it over HTTP."""

    def __init__(self, data, empty=False):
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            self.port = s.getsockname()[1]
        self.app = demo_app(data, self.port, empty, speed=0)
        self.srv = uvicorn.Server(uvicorn.Config(self.app, host="127.0.0.1", port=self.port, log_level="error"))
        self.thread = threading.Thread(target=self.srv.run, daemon=True)
        self.thread.start()
        self.url = f"http://127.0.0.1:{self.port}"
        for _ in range(200):
            if getattr(self.app.state, "demo_ready", None) and self.app.state.demo_ready.is_set():
                break
            time.sleep(0.05)
        self.engine = self.app.state.models.engine

    def client(self, token=None):
        return httpx.Client(base_url=self.url, headers={"Authorization": f"Bearer {token}"} if token else {}, timeout=30)

    def close(self):
        self.srv.should_exit = True
        self.thread.join(10)


@pytest.fixture(scope="module")
def server(tmp_path_factory):
    s = Server(tmp_path_factory.mktemp("data"))
    yield s
    s.close()


@pytest.fixture
def empty(tmp_path):
    s = Server(tmp_path, empty=True)
    yield s
    s.close()


@pytest.fixture(scope="module")
def api(server):
    r = server.client().post("/api/v1/auth/login", json={"email": EMAIL, "password": PASSWORD, "device": "tests"})
    with server.client(r.json()["token"]) as c:
        yield c


