#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <d3d11.h>
#include <dxgi.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <string>
#include <vector>

struct FrameHeader {
    uint32_t magic;
    int32_t width;
    int32_t height;
    int32_t ver;
};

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

int main(int argc, char** argv) {
    if (argc < 4) {
        fprintf(stderr, "usage: dx_cad_host <frame_rgba_path> <pipe_path> <tab_id>\n");
        return 1;
    }
    const char* raw_path = argv[1];
    std::string pipe_path = argv[2];
    std::string tab_id = argv[3];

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
                    bgra.resize((size_t)w * (size_t)h * 4);
                }

                const uint8_t* src = mapped + 16;
                uint8_t* dst = bgra.data();
                size_t pxCount = (size_t)w * (size_t)h;
                for (size_t i = 0; i < pxCount; i++) {
                    dst[0] = src[2]; // B
                    dst[1] = src[1]; // G
                    dst[2] = src[0]; // R
                    dst[3] = src[3]; // A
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
