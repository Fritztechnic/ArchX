// Implements the loopback TCP server and its poll-based shutdown wake-up.

#include "dmx/include/link/link_server.h"

#include <utility>
#include <netinet/in.h>
#include <sys/poll.h>
#include <sys/socket.h>
#include <cerrno>
#include <cstdint>
#include <exception>
#include <fcntl.h>
#include <unistd.h>

#include "dmx/include/link/link_session.h"


namespace archx::dmx::link {

namespace {
constexpr int kAcceptRetryMs = 50;
}  // namespace

LinkServer::LinkServer(FrameSink& sink, PayloadParser parser, StatusSource status)
    : sink_(sink), parser_(std::move(parser)), status_(std::move(status)) {}

LinkServer::~LinkServer() { stop(); }

bool LinkServer::start(std::uint16_t port) {
  if (running_.load()) {
    return false;
  }

  // Non-blocking: a client that gives up between poll() and accept() must not block the network thread.
  listenFd_.reset(socket(AF_INET, SOCK_STREAM | SOCK_NONBLOCK | SOCK_CLOEXEC, 0));
  if (listenFd_.get() < 0) {
    return false;
  }

  int reuse = 1;
  if (setsockopt(listenFd_.get(), SOL_SOCKET, SO_REUSEADDR, reinterpret_cast<const char*>(&reuse), sizeof(reuse)) == -1) {
    listenFd_.reset();
    return false;
  }

  sockaddr_in address{};
  address.sin_family = AF_INET;
  address.sin_port = htons(port);
  address.sin_addr.s_addr = htonl(INADDR_LOOPBACK);

  if (bind(listenFd_.get(), reinterpret_cast<const sockaddr*>(&address), sizeof(address)) == -1) {
    listenFd_.reset();
    return false;
  }

  if (listen(listenFd_.get(), SOMAXCONN) == -1) {
    listenFd_.reset();
    return false;
  }

  sockaddr_in boundaddress{};
  socklen_t boundaddress_length = sizeof(boundaddress);

  if (getsockname(listenFd_.get(), reinterpret_cast<sockaddr*>(&boundaddress), &boundaddress_length) == -1) {
    listenFd_.reset();
    return false;
  }

  port_ = ntohs(boundaddress.sin_port);

  int pipeFds[2];
  if (pipe2(pipeFds, O_CLOEXEC) == -1) {
    listenFd_.reset();
    port_ = 0;
    return false;
  }

  wakeRead_.reset(pipeFds[0]);
  wakeWrite_.reset(pipeFds[1]);

  running_.store(true);
  thread_ = std::thread(&LinkServer::run, this);

  return true;
}

void LinkServer::stop() {
  if (running_.load()) {
    running_.store(false);

    if (wakeWrite_.get() >= 0) {
      const std::uint8_t byte = 1;
      (void)write(wakeWrite_.get(), &byte, 1);
    }

    if (thread_.joinable()) {
      thread_.join();
    }

    wakeRead_.reset();
    wakeWrite_.reset();
    listenFd_.reset();
    port_ = 0;
  }
}

void LinkServer::notify() {
  if (running_.load() && status_) {
    const std::uint8_t byte = 1;
    (void)write(wakeWrite_.get(), &byte, 1);
  }
}

bool LinkServer::sendStatus(int client) {
  if (!status_) {
    return true;
  }
  std::vector<std::uint8_t> message;
  try {
    message = encodeFrame(status_());
  } catch (const std::exception&) {
    return true;  // Too large to send. An exception must not leave the network thread: it would end the whole program.
  }
  // A status is far smaller than the send buffer. If it does not fit, the client has stopped reading, and waiting
  // for it would hold up the light.
  const ssize_t sent = send(client, message.data(), message.size(), MSG_DONTWAIT | MSG_NOSIGNAL);
  return sent == static_cast<ssize_t>(message.size());
}

void LinkServer::run() {
  LinkSession session(sink_, parser_);
  UniqueFd clientFd;
  while (running_.load()) {
    pollfd fds[3];
    nfds_t nfds = 0;

    fds[nfds++] = {wakeRead_.get(), POLLIN, 0};
    fds[nfds++] = {listenFd_.get(), POLLIN, 0};
    if (clientFd.get() >= 0) {
      fds[nfds++] = {clientFd.get(), POLLIN, 0};
    }

    const int ready = poll(fds, nfds, -1);
    if (ready < 0) {

      if (errno == EINTR) {
        continue;
      }
      break;
    }
    if (fds[0].revents & POLLIN) {
      std::uint8_t woken[64];
      (void)read(wakeRead_.get(), woken, sizeof(woken));
      if (!running_.load()) {
        break;
      }
      if (clientFd.get() >= 0 && !sendStatus(clientFd.get())) {
        clientFd.reset();
      }
      continue;
    }

    if (fds[1].revents & POLLIN) {
      const int fd = accept4(listenFd_.get(), nullptr, nullptr, SOCK_CLOEXEC);
      if (fd >= 0) {
        clientFd.reset(fd);
        session.reset();
        ++accepted_;
        if (!sendStatus(fd)) {
          clientFd.reset();
        }
        continue;
      }
      if (errno == EMFILE || errno == ENFILE || errno == ENOBUFS || errno == ENOMEM) {
        // The connection stays in the queue, so poll() would report it again at once. Give the system time to
        // recover instead of spinning; the wake pipe still ends the wait. The current client continues below.
        pollfd wake{wakeRead_.get(), POLLIN, 0};
        (void)poll(&wake, 1, kAcceptRetryMs);
      }
    }
    if (nfds == 3 && (fds[2].revents & (POLLIN | POLLHUP | POLLERR))) {
      std::uint8_t buffer[4096];
      const ssize_t n = recv(clientFd.get(), buffer, sizeof(buffer), 0);

      if (n > 0) {
        if (!session.onBytes(buffer, static_cast<std::size_t>(n))) {
          clientFd.reset();
        }
      } else if (n == 0) {
        clientFd.reset();
      } else if (errno != EINTR) {
        clientFd.reset();
      }
    }
  }
}

}  // namespace archx::dmx::link
