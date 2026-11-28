//! Container healthcheck client. Distroless images have no shell or curl, so each service binary
//! answers `<binary> healthcheck` by calling its own `/health` over loopback.

use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;

const TIMEOUT: Duration = Duration::from_secs(2);
/// Only the status line is needed; never read an unbounded response.
const MAX_RESPONSE: u64 = 1024;

/// `Ok` when `GET /health` on `127.0.0.1:port` answers 200 within the timeout.
pub async fn probe(port: u16) -> Result<(), String> {
    tokio::time::timeout(TIMEOUT, request(port))
        .await
        .map_err(|_| format!("no answer within {TIMEOUT:?}"))?
}

async fn request(port: u16) -> Result<(), String> {
    let mut stream = TcpStream::connect(("127.0.0.1", port))
        .await
        .map_err(|e| format!("connect: {e}"))?;
    stream
        .write_all(b"GET /health HTTP/1.0\r\nHost: localhost\r\n\r\n")
        .await
        .map_err(|e| format!("write: {e}"))?;
    let mut response = Vec::new();
    stream
        .take(MAX_RESPONSE)
        .read_to_end(&mut response)
        .await
        .map_err(|e| format!("read: {e}"))?;
    let status_line = response.split(|&b| b == b'\r').next().unwrap_or_default();
    match status_line.split(|&b| b == b' ').nth(1) {
        Some(b"200") => Ok(()),
        _ => Err(format!(
            "unexpected status line: {}",
            String::from_utf8_lossy(status_line)
        )),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::net::TcpListener;

    /// Serves one connection with a fixed response and returns the port.
    async fn serve_once(response: &'static [u8]) -> u16 {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let port = listener.local_addr().unwrap().port();
        tokio::spawn(async move {
            let (mut socket, _) = listener.accept().await.unwrap();
            let mut buf = [0u8; 256];
            let _ = socket.read(&mut buf).await;
            socket.write_all(response).await.unwrap();
        });
        port
    }

    #[tokio::test]
    async fn ok_on_200() {
        let port = serve_once(b"HTTP/1.1 200 OK\r\ncontent-length: 0\r\n\r\n").await;
        assert_eq!(probe(port).await, Ok(()));
    }

    #[tokio::test]
    async fn fails_on_other_status() {
        let port = serve_once(b"HTTP/1.1 503 Service Unavailable\r\n\r\n").await;
        assert!(probe(port).await.unwrap_err().contains("503"));
    }

    #[tokio::test]
    async fn fails_when_nothing_listens() {
        let port = {
            let l = TcpListener::bind("127.0.0.1:0").await.unwrap();
            l.local_addr().unwrap().port()
        };
        assert!(probe(port).await.unwrap_err().starts_with("connect"));
    }
}
