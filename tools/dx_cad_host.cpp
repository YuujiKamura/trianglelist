#define WIN32_LEAN_AND_MEAN
#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <d3d11.h>
#include <dxgi.h>
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <atomic>
#include <condition_variable>
#include <deque>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

struct FrameHeader {
    uint32_t magic;
    int32_t width;
    int32_t height;
    int32_t ver;
};

static std::atomic<int> g_texW{0};
static std::atomic<int> g_texH{0};
static std::string g_liveUrlFile;

static std::string base64_encode(const std::string& in) {
    static const char* tbl = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    std::string out;
    int val = 0, valb = -6;
    for (unsigned char c : in) {
        val = (val << 8) + c;
        valb += 8;
        while (valb >= 0) {
            out.push_back(tbl[(val >> valb) & 0x3F]);
            valb -= 6;
        }
    }
    if (valb > -6) out.push_back(tbl[((val << 8) >> (valb + 8)) & 0x3F]);
    while (out.size() % 4) out.push_back('=');
    return out;
}

static bool send_pipe_cmd(const std::string& pipe_name, const std::string& cmd, std::string& resp) {
    HANDLE h = CreateFileA(pipe_name.c_str(), GENERIC_READ | GENERIC_WRITE, 0, NULL, OPEN_EXISTING, 0, NULL);
    if (h == INVALID_HANDLE_VALUE) return false;
    std::string line = cmd + "\n";
    DWORD written = 0;
    WriteFile(h, line.data(), (DWORD)line.size(), &written, NULL);
    char buf[1024];
    DWORD rd = 0;
    BOOL ok = ReadFile(h, buf, sizeof(buf) - 1, &rd, NULL);
    CloseHandle(h);
    if (ok && rd > 0) {
        buf[rd] = '\0';
        resp = buf;
        return true;
    }
    return false;
}

static int read_live_port() {
    FILE* f = fopen(g_liveUrlFile.c_str(), "rb");
    if (!f) return 0;
    char buf[256] = {};
    size_t n = fread(buf, 1, sizeof(buf) - 1, f);
    fclose(f);
    if (n == 0) return 0;
    const char* colon = strrchr(buf, ':');
    if (!colon) return 0;
    return atoi(colon + 1);
}

static void post_live_action(const std::string& body) {
    int port = read_live_port();
    if (port <= 0) return;
    SOCKET s = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
    if (s == INVALID_SOCKET) return;
    sockaddr_in addr{};
    addr.sin_family = AF_INET;
    addr.sin_port = htons((u_short)port);
    addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    if (connect(s, (sockaddr*)&addr, sizeof(addr)) == 0) {
        char hdr[512];
        int hlen = snprintf(
            hdr, sizeof(hdr),
            "POST /action HTTP/1.1\r\n"
            "Host: 127.0.0.1:%d\r\n"
            "X-TriangleList-Live: 1\r\n"
            "Content-Type: text/plain; charset=utf-8\r\n"
            "Content-Length: %zu\r\n"
            "Connection: close\r\n\r\n",
            port, body.size());
        if (hlen > 0) {
            send(s, hdr, hlen, 0);
            send(s, body.data(), (int)body.size(), 0);
            char sink[512];
            while (recv(s, sink, sizeof(sink), 0) > 0) {}
        }
    }
    closesocket(s);
}

struct ActionItem {
    enum Kind { Move, Wheel, Other } kind;
    int x = 0;
    int y = 0;
    int wheelSteps = 0;
    std::string cmd;
};

static std::mutex g_actionMtx;
static std::condition_variable g_actionCv;
static std::deque<ActionItem> g_actionQueue;

static void enqueue_other(const std::string& cmd) {
    std::lock_guard<std::mutex> lk(g_actionMtx);
    g_actionQueue.push_back(ActionItem{ActionItem::Other, 0, 0, 0, cmd});
    g_actionCv.notify_one();
}

static void enqueue_move(int x, int y) {
    std::lock_guard<std::mutex> lk(g_actionMtx);
    if (!g_actionQueue.empty() && g_actionQueue.back().kind == ActionItem::Move) {
        g_actionQueue.back().x = x;
        g_actionQueue.back().y = y;
    } else {
        g_actionQueue.push_back(ActionItem{ActionItem::Move, x, y, 0, {}});
    }
    g_actionCv.notify_one();
}

static void enqueue_wheel(int x, int y, int step) {
    std::lock_guard<std::mutex> lk(g_actionMtx);
    if (!g_actionQueue.empty() && g_actionQueue.back().kind == ActionItem::Wheel) {
        g_actionQueue.back().x = x;
        g_actionQueue.back().y = y;
        g_actionQueue.back().wheelSteps += step;
    } else {
        g_actionQueue.push_back(ActionItem{ActionItem::Wheel, x, y, step, {}});
    }
    g_actionCv.notify_one();
}

static void http_sender_loop() {
    for (;;) {
        ActionItem item;
        {
            std::unique_lock<std::mutex> lk(g_actionMtx);
            g_actionCv.wait(lk, [] { return !g_actionQueue.empty(); });
            item = std::move(g_actionQueue.front());
            g_actionQueue.pop_front();
        }
        std::string cmd;
        if (item.kind == ActionItem::Move) {
            char buf[64];
            snprintf(buf, sizeof(buf), "move %d %d", item.x, item.y);
            cmd = buf;
        } else if (item.kind == ActionItem::Wheel) {
            if (item.wheelSteps == 0) continue;
            double scale = pow(1.35, (double)item.wheelSteps);
            if (scale < 0.25) scale = 0.25;
            if (scale > 4.0) scale = 4.0;
            char buf[96];
            snprintf(buf, sizeof(buf), "pinch %d %d %.3f", item.x, item.y, scale);
            cmd = buf;
        } else {
            cmd = item.cmd;
        }
        printf("SURFACE_EVT -> %s\n", cmd.c_str());
        fflush(stdout);
        post_live_action(cmd.c_str());
    }
}

static void surface_event_loop(DWORD pid) {
    char pipeName[128];
    snprintf(pipeName, sizeof(pipeName), "\\\\.\\pipe\\ghostty-surface-evt-%lu", (unsigned long)pid);
    HANDLE hPipe = CreateNamedPipeA(
        pipeName,
        PIPE_ACCESS_INBOUND,
        PIPE_TYPE_BYTE | PIPE_READMODE_BYTE | PIPE_WAIT,
        4, 4096, 4096, 0, NULL);
    if (hPipe == INVALID_HANDLE_VALUE) {
        fprintf(stderr, "CreateNamedPipeA(%s) failed err=%lu\n", pipeName, GetLastError());
        return;
    }

    bool pressed = false;
    std::string pending;

    for (;;) {
        BOOL connected = ConnectNamedPipe(hPipe, NULL) ? TRUE : (GetLastError() == ERROR_PIPE_CONNECTED);
        if (!connected) {
            Sleep(10);
            continue;
        }
        char buf[1024];
        DWORD rd = 0;
        while (ReadFile(hPipe, buf, sizeof(buf), &rd, NULL) && rd > 0) {
            pending.append(buf, rd);
            size_t pos;
            while ((pos = pending.find('\n')) != std::string::npos) {
                std::string line = pending.substr(0, pos);
                pending.erase(0, pos + 1);
                if (!line.empty() && line.back() == '\r') line.pop_back();
                if (line.empty()) continue;

                int w = g_texW.load();
                int h = g_texH.load();
                if (strncmp(line.c_str(), "PTR|", 4) == 0 && w > 0 && h > 0) {
                    char kind[32] = {};
                    double xn = 0.0, yn = 0.0;
                    int wheel = 0;
                    unsigned int buttons = 0;
                    if (sscanf(line.c_str() + 4, "%31[^|]|%lf|%lf|%d|%u", kind, &xn, &yn, &wheel, &buttons) >= 3) {
                        int x = (int)llround(xn * (double)(w * 2));
                        int y = (int)llround(yn * (double)(h * 2));
                        if (strcmp(kind, "press") == 0) {
                            pressed = true;
                            char cmd[64];
                            snprintf(cmd, sizeof(cmd), "down %d %d", x, y);
                            enqueue_other(cmd);
                        } else if (strcmp(kind, "move") == 0) {
                            if (pressed) {
                                enqueue_move(x, y);
                            }
                        } else if (strcmp(kind, "release") == 0) {
                            if (pressed) {
                                pressed = false;
                                char cmd[64];
                                snprintf(cmd, sizeof(cmd), "up %d %d", x, y);
                                enqueue_other(cmd);
                            }
                        } else if (strcmp(kind, "cancel") == 0) {
                            if (pressed) {
                                pressed = false;
                                char cmd[64];
                                snprintf(cmd, sizeof(cmd), "cancel %d %d", x, y);
                                enqueue_other(cmd);
                            }
                        } else if (strcmp(kind, "wheel") == 0 && wheel != 0) {
                            enqueue_wheel(x, y, wheel > 0 ? 1 : -1);
                        }
                    }
                } else if (strncmp(line.c_str(), "KEY|down|", 9) == 0) {
                    unsigned int vk = 0, mods = 0;
                    if (sscanf(line.c_str() + 9, "%u|%u", &vk, &mods) >= 1) {
                        if (vk == VK_RETURN) enqueue_other("enter");
                        else if (vk == VK_ESCAPE) enqueue_other("back");
                    }
                }
            }
        }
        DisconnectNamedPipe(hPipe);
    }
}

static std::string derive_live_url_path(const char* raw_path) {
    std::string p(raw_path);
    size_t slash = p.find_last_of("\\/");
    if (slash == std::string::npos) return "live-url.txt";
    return p.substr(0, slash + 1) + "live-url.txt";
}

int main(int argc, char** argv) {
    if (argc < 4) {
        fprintf(stderr, "usage: dx_cad_host <frame_rgba_path> <pipe_path> <tab_id> [live_url_txt]\n");
        return 1;
    }
    const char* raw_path = argv[1];
    std::string pipe_path = argv[2];
    std::string tab_id = argv[3];
    g_liveUrlFile = (argc >= 5) ? argv[4] : derive_live_url_path(raw_path);

    WSADATA wsa{};
    WSAStartup(MAKEWORD(2, 2), &wsa);

    D3D_FEATURE_LEVEL fl;
    ID3D11Device* d3d = nullptr;
    ID3D11DeviceContext* d3dCtx = nullptr;
    if (FAILED(D3D11CreateDevice(NULL, D3D_DRIVER_TYPE_HARDWARE, NULL,
            D3D11_CREATE_DEVICE_BGRA_SUPPORT, NULL, 0, D3D11_SDK_VERSION, &d3d, &fl, &d3dCtx))) {
        fprintf(stderr, "D3D11CreateDevice failed\n");
        return 2;
    }

    ID3D11Texture2D* tex = nullptr;
    HANDLE sharedHandle = NULL;
    int texW = 0, texH = 0;
    DWORD pid = GetCurrentProcessId();
    std::thread httpThread(http_sender_loop);
    httpThread.detach();
    std::thread evtThread(surface_event_loop, pid);
    evtThread.detach();

    char handleHex[32] = {};
    std::string captionB64 = base64_encode("TriangleList Android Live (DirectX 11)");
    std::vector<uint8_t> bgra;

    HANDLE hFile = INVALID_HANDLE_VALUE;
    HANDLE hMap = NULL;
    const uint8_t* mapped = nullptr;
    size_t mappedSize = 0;
    int32_t lastVer = 0;

    for (;;) {
        if (!mapped) {
            hFile = CreateFileA(raw_path, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
            if (hFile != INVALID_HANDLE_VALUE) {
                LARGE_INTEGER sz{};
                GetFileSizeEx(hFile, &sz);
                if (sz.QuadPart > 16) {
                    hMap = CreateFileMappingA(hFile, NULL, PAGE_READONLY, 0, 0, NULL);
                    if (hMap) {
                        mapped = (const uint8_t*)MapViewOfFile(hMap, FILE_MAP_READ, 0, 0, 0);
                        mappedSize = (size_t)sz.QuadPart;
                    }
                }
                if (!mapped) {
                    if (hMap) { CloseHandle(hMap); hMap = NULL; }
                    CloseHandle(hFile);
                    hFile = INVALID_HANDLE_VALUE;
                }
            }
        }

        if (mapped && mappedSize > 16) {
            const FrameHeader* hdr = (const FrameHeader*)mapped;
            int32_t ver = hdr->ver;
            int32_t w = hdr->width;
            int32_t h = hdr->height;
            size_t needed = 16 + (size_t)w * (size_t)h * 4;
            if (hdr->magic == 0x544C4458 && ver > 0 && ver != lastVer && w > 0 && h > 0 && mappedSize >= needed) {
                if (!tex || w != texW || h != texH) {
                    if (tex) { tex->Release(); tex = nullptr; }
                    D3D11_TEXTURE2D_DESC td{};
                    td.Width = (UINT)w;
                    td.Height = (UINT)h;
                    td.MipLevels = 1;
                    td.ArraySize = 1;
                    td.Format = DXGI_FORMAT_B8G8R8A8_UNORM;
                    td.SampleDesc.Count = 1;
                    td.Usage = D3D11_USAGE_DEFAULT;
                    td.BindFlags = D3D11_BIND_RENDER_TARGET | D3D11_BIND_SHADER_RESOURCE;
                    td.MiscFlags = D3D11_RESOURCE_MISC_SHARED;
                    if (FAILED(d3d->CreateTexture2D(&td, NULL, &tex))) return 3;
                    IDXGIResource* dxgiRes = nullptr;
                    if (FAILED(tex->QueryInterface(__uuidof(IDXGIResource), (void**)&dxgiRes)) ||
                        FAILED(dxgiRes->GetSharedHandle(&sharedHandle))) return 4;
                    dxgiRes->Release();
                    snprintf(handleHex, sizeof(handleHex), "0x%llX", (unsigned long long)(uintptr_t)sharedHandle);
                    texW = w;
                    texH = h;
                    g_texW.store(w);
                    g_texH.store(h);
                    bgra.resize((size_t)w * (size_t)h * 4);
                }

                // frame.rgba pixel format is fixed to BGRA (B, G, R, A), matching DXGI_FORMAT_B8G8R8A8_UNORM.
                const uint8_t* src = mapped + 16;
                uint8_t* dst = bgra.data();
                size_t pxCount = (size_t)w * (size_t)h;
                for (size_t i = 0; i < pxCount; i++) {
                    dst[0] = src[0]; // B
                    dst[1] = src[1]; // G
                    dst[2] = src[2]; // R
                    dst[3] = 0xFF;   // opaque A so DirectComposition never bleeds through
                    src += 4;
                    dst += 4;
                }

                d3dCtx->UpdateSubresource(tex, 0, NULL, bgra.data(), (UINT)(w * 4), 0);
                d3dCtx->Flush();
                lastVer = ver;

                char wire[512];
                snprintf(wire, sizeof(wire), "SET_TAB_SURFACE|id=%s|right|520|%lu|%s|%s",
                         tab_id.c_str(), (unsigned long)pid, handleHex, captionB64.c_str());
                std::string resp;
                send_pipe_cmd(pipe_path, wire, resp);
                printf("PRESENT_RAW ver=%d %dx%d -> %s", ver, w, h, resp.c_str());
                fflush(stdout);
            }
        }
        Sleep(16);
    }
    return 0;
}
