#pragma once
// Hilfe: Mini-Testrahmen für die Mess-Tests (ohne Abhängigkeiten; gleiche Namen wie in dmx/tests/link/test_support.h).
#include <arpa/inet.h>
#include <netinet/in.h>
#include <sys/socket.h>
#include <unistd.h>

#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <fstream>
#include <functional>
#include <sstream>
#include <string>
#include <thread>
#include <type_traits>
#include <vector>

#include "../include/bench/todo.h"

#ifndef ARCHX_BENCH_VECTORS_PATH
#error "ARCHX_BENCH_VECTORS_PATH muss auf schema/testdata/bench_probe_vectors.txt zeigen (siehe CMake/run_bench_tests.sh)"
#endif

namespace archx::benchtest {

using Bytes = std::vector<std::uint8_t>;

struct CheckFailure : std::runtime_error {
  using std::runtime_error::runtime_error;
};
struct TestCase { const char* name; void (*fn)(); };
inline std::vector<TestCase>& registry() { static std::vector<TestCase> r; return r; }
struct Registrar { Registrar(const char* n, void (*f)()) { registry().push_back({n, f}); } };

template <class T>
std::string show(const T& v) {
  if constexpr (std::is_enum_v<T>) {
    return std::to_string(static_cast<long long>(v));
  } else if constexpr (std::is_same_v<T, Bytes>) {
    static const char* d = "0123456789abcdef";
    std::string s;
    for (std::size_t i = 0; i < v.size() && i < 24; ++i) { s += d[v[i] >> 4]; s += d[v[i] & 15]; }
    return v.size() > 24 ? s + "..(" + std::to_string(v.size()) + " Bytes)" : (s.empty() ? "(leer)" : s);
  } else {
    std::ostringstream o;
    o << v;
    return o.str();
  }
}

#define TEST(name)                                                    \
  static void name();                                                 \
  static ::archx::benchtest::Registrar registrar_##name(#name, &name); \
  static void name()

#define ARCHX_FAIL_AT(msg) \
  throw ::archx::benchtest::CheckFailure(std::string(__FILE__) + ":" + std::to_string(__LINE__) + ": " + (msg))
#define CHECK(cond) do { if (!(cond)) ARCHX_FAIL_AT("CHECK(" #cond ")"); } while (0)
#define CHECK_EQ(a, b)                                                                       \
  do {                                                                                       \
    auto&& va_ = (a);                                                                        \
    auto&& vb_ = (b);                                                                        \
    if (!(va_ == vb_))                                                                       \
      ARCHX_FAIL_AT(std::string("CHECK_EQ(" #a ", " #b "): ") + ::archx::benchtest::show(va_) + \
                    " != " + ::archx::benchtest::show(vb_));                                 \
  } while (0)
#define CHECK_NEAR(a, b, eps)                                                                    \
  do {                                                                                           \
    double va_ = static_cast<double>(a), vb_ = static_cast<double>(b);                           \
    if (!(std::fabs(va_ - vb_) <= (eps)))                                                        \
      ARCHX_FAIL_AT(std::string("CHECK_NEAR(" #a ", " #b "): ") + std::to_string(va_) + " vs " + \
                    std::to_string(vb_));                                                        \
  } while (0)
#define CHECK_THROWS(expr, ExcType)                                           \
  do {                                                                        \
    bool thrown_ = false;                                                     \
    try { (void)(expr); } catch (const ExcType&) { thrown_ = true; }           \
    if (!thrown_) ARCHX_FAIL_AT("erwartet " #ExcType " bei " #expr);          \
  } while (0)

inline int runAll() {
  int failed = 0, todo = 0, passed = 0;
  for (auto& t : registry()) {
    try {
      t.fn();
      ++passed;
      std::printf("  ok    %s\n", t.name);
    } catch (const archx::NotImplemented& e) {
      ++todo; ++failed;
      std::printf("  TODO  %s  (%s)\n", t.name, e.what());
    } catch (const std::exception& e) {
      ++failed;
      std::printf("  FAIL  %s\n        %s\n", t.name, e.what());
    }
  }
  std::printf("%d ok, %d fehlgeschlagen (davon %d noch TODO)\n", passed, failed, todo);
  return failed == 0 ? 0 : 1;
}
#define ARCHX_TEST_MAIN() int main() { return ::archx::benchtest::runAll(); }

inline bool waitFor(const std::function<bool()>& pred, int timeoutMs = 2000) {
  auto end = std::chrono::steady_clock::now() + std::chrono::milliseconds(timeoutMs);
  while (std::chrono::steady_clock::now() < end) {
    if (pred()) return true;
    std::this_thread::sleep_for(std::chrono::milliseconds(2));
  }
  return pred();
}
inline void sleepMs(int ms) { std::this_thread::sleep_for(std::chrono::milliseconds(ms)); }

inline Bytes fromHex(const std::string& h) {
  Bytes b;
  for (std::size_t i = 0; i + 1 < h.size(); i += 2) b.push_back(static_cast<std::uint8_t>(std::stoi(h.substr(i, 2), nullptr, 16)));
  return b;
}

struct ProbeVector { std::string name; std::uint64_t seq; std::int64_t send_ns; std::size_t size; Bytes bytes; };
inline const std::vector<ProbeVector>& probeVectors() {
  static std::vector<ProbeVector> v = [] {
    std::vector<ProbeVector> out;
    std::ifstream in(ARCHX_BENCH_VECTORS_PATH);
    if (!in) throw std::runtime_error(std::string("Referenzdatei nicht lesbar: ") + ARCHX_BENCH_VECTORS_PATH);
    std::string line;
    while (std::getline(in, line)) {
      if (line.empty() || line[0] == '#') continue;
      std::vector<std::string> f;
      std::stringstream ss(line);
      std::string part;
      while (std::getline(ss, part, '|')) f.push_back(part);
      if (f.size() == 6 && f[0] == "probe")
        out.push_back({f[1], std::stoull(f[2]), std::stoll(f[3]), static_cast<std::size_t>(std::stoul(f[4])), fromHex(f[5])});
    }
    if (out.empty()) throw std::runtime_error("Referenzdatei leer/unlesbar");
    return out;
  }();
  return v;
}

// Roher TCP-Client für Tests (verbinden, Bytes senden, schließen).
class RawClient {
 public:
  ~RawClient() { close(); }
  bool connect(std::uint16_t port) {
    close();
    fd_ = ::socket(AF_INET, SOCK_STREAM, 0);
    sockaddr_in a{};
    a.sin_family = AF_INET;
    a.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    a.sin_port = htons(port);
    if (fd_ < 0 || ::connect(fd_, reinterpret_cast<sockaddr*>(&a), sizeof a) != 0) { close(); return false; }
    return true;
  }
  bool sendAll(const Bytes& b) {
    std::size_t off = 0;
    while (off < b.size()) {
      ssize_t n = ::send(fd_, b.data() + off, b.size() - off, MSG_NOSIGNAL);
      if (n <= 0) return false;
      off += static_cast<std::size_t>(n);
    }
    return true;
  }
  bool sendBytewise(const Bytes& b) {
    for (auto x : b) {
      if (::send(fd_, &x, 1, MSG_NOSIGNAL) != 1) return false;
      std::this_thread::sleep_for(std::chrono::microseconds(100));
    }
    return true;
  }
  void close() { if (fd_ >= 0) ::close(fd_); fd_ = -1; }
 private:
  int fd_ = -1;
};

inline Bytes framed(const Bytes& payload) {
  Bytes o;
  for (int k = 0; k < 4; ++k) o.push_back(static_cast<std::uint8_t>((payload.size() >> (8 * k)) & 0xFF));
  o.insert(o.end(), payload.begin(), payload.end());
  return o;
}

}  // namespace archx::benchtest
