#!/usr/bin/env python3
"""Exercise the bounded IRC registration and HTTP response reads."""

import runpy
import socket
import ssl
from pathlib import Path
from unittest.mock import MagicMock, Mock, patch


if __name__ == "__main__":
    probe = runpy.run_path(str(Path(__file__).resolve().parents[1] / "fixtures/filehost-probe.py"))
    advertised_filehost = probe["advertised_filehost"]
    endpoint = "https://10.0.2.2:6696/uploads"
    sock = Mock()
    sock.recv.side_effect = [
        b":localhost CAP * LS :sasl\r\n",
        b":localhost CAP * ACK :sasl\r\n",
        b"AUTHENTICATE +\r\n",
        b":localhost 903 nick :SASL success\r\n:localhost 005 nick CASEMAPPING=ascii\r\n"
        b":localhost CAP nick NEW :message-tags\r\n:localhost 001 nick :Welcome\r\n"
        b":localhost 005 nick CHANTYPES=# :soju.im/FILEHOST=https://wrong.example\r\n"
        b":localhost NOTICE nick :005 soju.im/FILEHOST=https://wrong.example\r\n"
        b"PING :proof\r\n@tag=value :localhost 005 nick soju.im/FIL",
        f"EHOST={endpoint} :are supported\r".encode(),
        b"\n",
    ]
    with patch.object(socket, "create_connection"), patch.object(ssl, "create_default_context") as context:
        context.return_value.wrap_socket.return_value = sock
        assert advertised_filehost("127.0.0.1", 6697, "motd", "motdtest", "libera") == endpoint
        sock.sendall.assert_any_call(b"PONG :proof\r\n")
        assert sock.recv.call_count == 6, "accepted an incomplete IRC line"

        sock.recv.side_effect = [b"a" * probe["MAX_IRC_LINE_BYTES"]]
        try:
            advertised_filehost("127.0.0.1", 6697, "motd", "motdtest", "libera")
        except AssertionError as error:
            assert "oversized IRC line" in str(error)
        else:
            raise AssertionError("accepted an oversized IRC line")

    connection = MagicMock()
    response = connection.getresponse.return_value.__enter__.return_value
    response.status = 200
    response.read.return_value = b"x"
    _, body = probe["request"](connection, "GET", "/uploads/result.ogg", 200)
    response.read.assert_called_once_with(1)
    assert body == b"x", "dropped the byte that proves the upload is nonempty"
