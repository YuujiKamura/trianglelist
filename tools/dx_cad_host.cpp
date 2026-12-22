#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <winhttp.h>
#include <d3d11.h>
#include <dxgi1_2.h>
#include <d2d1_1.h>
#include <dwrite.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <string>
#include <vector>

struct Tri {
    int n;
    bool cur;
    float x[3], y[3];
    float len[3];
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

static bool http_get(int port, const wchar_t* path, std::string& out) {
    out.clear();
    HINTERNET ses = WinHttpOpen(L"TriangleListDX/1.0", WINHTTP_ACCESS_TYPE_NO_PROXY, NULL, NULL, 0);
    if (!ses) return false;
    HINTERNET con = WinHttpConnect(ses, L"127.0.0.1", (INTERNET_PORT)port, 0);
    if (!con) { WinHttpCloseHandle(ses); return false; }
    HINTERNET req = WinHttpOpenRequest(con, L"GET", path, NULL, WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES, 0);
    if (!req) { WinHttpCloseHandle(con); WinHttpCloseHandle(ses); return false; }
    BOOL ok = WinHttpSendRequest(req, WINHTTP_NO_ADDITIONAL_HEADERS, 0, WINHTTP_NO_REQUEST_DATA, 0, 0, 0)
           && WinHttpReceiveResponse(req, NULL);
    if (ok) {
        DWORD avail = 0;
        while (WinHttpQueryDataAvailable(req, &avail) && avail > 0) {
            size_t old = out.size();
            out.resize(old + avail);
            DWORD read = 0;
            if (!WinHttpReadData(req, &out[old], avail, &read)) break;
            out.resize(old + read);
        }
    }
    WinHttpCloseHandle(req);
    WinHttpCloseHandle(con);
    WinHttpCloseHandle(ses);
    return ok && !out.empty();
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

static bool parse_primitives(const std::string& json, long long& ver, int& triCount, double& area, std::vector<Tri>& tris) {
    tris.clear();
    const char* p = strstr(json.c_str(), "\"ver\":");
    if (!p) return false;
    ver = _atoi64(p + 6);
    if (const char* q = strstr(json.c_str(), "\"triCount\":")) triCount = atoi(q + 11);
    if (const char* q = strstr(json.c_str(), "\"area\":")) area = atof(q + 7);
    const char* arr = strstr(json.c_str(), "\"tris\":[");
    if (!arr) return true;
    p = arr + 8;
    while ((p = strstr(p, "{\"n\":")) != NULL) {
        Tri t{};
        int cur = 0;
        if (sscanf(p, "{\"n\":%d,\"cur\":%*[a-z],\"p0\":[%f,%f],\"p1\":[%f,%f],\"p2\":[%f,%f],\"l\":[%f,%f,%f]}",
                   &t.n, &t.x[0], &t.y[0], &t.x[1], &t.y[1], &t.x[2], &t.y[2], &t.len[0], &t.len[1], &t.len[2]) == 10) {
            const char* cp = strstr(p, "\"cur\":");
            t.cur = (cp && strncmp(cp + 6, "true", 4) == 0);
            tris.push_back(t);
        }
        p += 5;
    }
    return true;
}

int main(int argc, char** argv) {
    if (argc < 4) {
        fprintf(stderr, "usage: dx_cad_host <http_port> <pipe_path> <tab_id>\n");
        return 1;
    }
    int http_port = atoi(argv[1]);
    std::string pipe_path = argv[2];
    std::string tab_id = argv[3];

    CoInitializeEx(NULL, COINIT_MULTITHREADED);

    const UINT W = 1040, H = 1440;
    D3D_FEATURE_LEVEL fl;
    ID3D11Device* d3d = nullptr;
    ID3D11DeviceContext* d3dCtx = nullptr;
    if (FAILED(D3D11CreateDevice(NULL, D3D_DRIVER_TYPE_HARDWARE, NULL,
            D3D11_CREATE_DEVICE_BGRA_SUPPORT, NULL, 0, D3D11_SDK_VERSION, &d3d, &fl, &d3dCtx))) {
        fprintf(stderr, "D3D11CreateDevice failed\n");
        return 2;
    }

    D3D11_TEXTURE2D_DESC td{};
    td.Width = W;
    td.Height = H;
    td.MipLevels = 1;
    td.ArraySize = 1;
    td.Format = DXGI_FORMAT_B8G8R8A8_UNORM;
    td.SampleDesc.Count = 1;
    td.Usage = D3D11_USAGE_DEFAULT;
    td.BindFlags = D3D11_BIND_RENDER_TARGET | D3D11_BIND_SHADER_RESOURCE;
    td.MiscFlags = D3D11_RESOURCE_MISC_SHARED;

    ID3D11Texture2D* tex = nullptr;
    if (FAILED(d3d->CreateTexture2D(&td, NULL, &tex))) {
        fprintf(stderr, "CreateTexture2D failed\n");
        return 3;
    }

    IDXGIResource* dxgiRes = nullptr;
    HANDLE sharedHandle = NULL;
    if (FAILED(tex->QueryInterface(__uuidof(IDXGIResource), (void**)&dxgiRes)) ||
        FAILED(dxgiRes->GetSharedHandle(&sharedHandle))) {
        fprintf(stderr, "GetSharedHandle failed\n");
        return 4;
    }

    IDXGIDevice* dxgiDev = nullptr;
    d3d->QueryInterface(__uuidof(IDXGIDevice), (void**)&dxgiDev);

    ID2D1Factory1* d2dFactory = nullptr;
    D2D1_FACTORY_OPTIONS fopt{};
    D2D1CreateFactory(D2D1_FACTORY_TYPE_SINGLE_THREADED, __uuidof(ID2D1Factory1), &fopt, (void**)&d2dFactory);

    ID2D1Device* d2dDev = nullptr;
    d2dFactory->CreateDevice(dxgiDev, &d2dDev);
    ID2D1DeviceContext* d2d = nullptr;
    d2dDev->CreateDeviceContext(D2D1_DEVICE_CONTEXT_OPTIONS_NONE, &d2d);

    IDXGISurface* dxgiSurf = nullptr;
    tex->QueryInterface(__uuidof(IDXGISurface), (void**)&dxgiSurf);
    D2D1_BITMAP_PROPERTIES1 bprops = D2D1::BitmapProperties1(
        D2D1_BITMAP_OPTIONS_TARGET | D2D1_BITMAP_OPTIONS_CANNOT_DRAW,
        D2D1::PixelFormat(DXGI_FORMAT_B8G8R8A8_UNORM, D2D1_ALPHA_MODE_PREMULTIPLIED));
    ID2D1Bitmap1* targetBmp = nullptr;
    d2d->CreateBitmapFromDxgiSurface(dxgiSurf, &bprops, &targetBmp);
    d2d->SetTarget(targetBmp);

    IDWriteFactory* dw = nullptr;
    DWriteCreateFactory(DWRITE_FACTORY_TYPE_SHARED, __uuidof(IDWriteFactory), (IUnknown**)&dw);
    IDWriteTextFormat* tfHud = nullptr;
    IDWriteTextFormat* tfDim = nullptr;
    IDWriteTextFormat* tfNum = nullptr;
    dw->CreateTextFormat(L"Yu Gothic UI", NULL, DWRITE_FONT_WEIGHT_SEMI_BOLD, DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_STRETCH_NORMAL, 26.0f, L"ja-jp", &tfHud);
    dw->CreateTextFormat(L"Segoe UI", NULL, DWRITE_FONT_WEIGHT_NORMAL, DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_STRETCH_NORMAL, 20.0f, L"en-us", &tfDim);
    dw->CreateTextFormat(L"Segoe UI", NULL, DWRITE_FONT_WEIGHT_BOLD, DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_STRETCH_NORMAL, 18.0f, L"en-us", &tfNum);
    tfNum->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_CENTER);
    tfNum->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);
    tfDim->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_CENTER);
    tfDim->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);

    ID2D1SolidColorBrush *brFill = nullptr, *brCurFill = nullptr, *brEdge = nullptr, *brCurEdge = nullptr, *brText = nullptr, *brHud = nullptr, *brBadge = nullptr, *brGrid = nullptr;
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x1C3B63, 0.88f), &brFill);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x25538A, 0.94f), &brCurFill);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x60A5FA, 0.95f), &brEdge);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0xFACC15, 1.0f), &brCurEdge);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0xF8FAFC, 1.0f), &brText);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x94A3B8, 1.0f), &brHud);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x0F172A, 0.90f), &brBadge);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x1E293B, 0.55f), &brGrid);

    DWORD pid = GetCurrentProcessId();
    char handleHex[32];
    snprintf(handleHex, sizeof(handleHex), "0x%llX", (unsigned long long)(uintptr_t)sharedHandle);
    std::string captionB64 = base64_encode("TriangleList DirectX 11 CAD");

    long long lastVer = -1;
    for (;;) {
        std::string json;
        if (http_get(http_port, L"/primitives", json)) {
            long long ver = -1;
            int triCount = 0;
            double area = 0.0;
            std::vector<Tri> tris;
            if (parse_primitives(json, ver, triCount, area, tris) && ver != lastVer) {
                lastVer = ver;

                d2d->BeginDraw();
                d2d->Clear(D2D1::ColorF(0x0B0F17, 1.0f));

                for (float gx = 0; gx < W; gx += 64.0f) d2d->DrawLine(D2D1::Point2F(gx, 0), D2D1::Point2F(gx, (float)H), brGrid, 1.0f);
                for (float gy = 0; gy < H; gy += 64.0f) d2d->DrawLine(D2D1::Point2F(0, gy), D2D1::Point2F((float)W, gy), brGrid, 1.0f);

                if (!tris.empty()) {
                    float minX = tris[0].x[0], maxX = minX, minY = tris[0].y[0], maxY = minY;
                    for (const auto& t : tris) {
                        for (int k = 0; k < 3; k++) {
                            if (t.x[k] < minX) minX = t.x[k];
                            if (t.x[k] > maxX) maxX = t.x[k];
                            if (t.y[k] < minY) minY = t.y[k];
                            if (t.y[k] > maxY) maxY = t.y[k];
                        }
                    }
                    float spanX = fmaxf(maxX - minX, 0.1f);
                    float spanY = fmaxf(maxY - minY, 0.1f);
                    float padL = 70.0f, padR = 70.0f, padT = 110.0f, padB = 70.0f;
                    float scale = fminf((W - padL - padR) / spanX, (H - padT - padB) / spanY);
                    float cx = (minX + maxX) * 0.5f;
                    float cy = (minY + maxY) * 0.5f;
                    float ox = W * 0.5f;
                    float oy = padT + (H - padT - padB) * 0.5f;
                    auto toScreen = [&](float wx, float wy) -> D2D1_POINT_2F {
                        return D2D1::Point2F(ox + (wx - cx) * scale, oy + (wy - cy) * scale);
                    };

                    for (const auto& t : tris) {
                        D2D1_POINT_2F pts[3] = { toScreen(t.x[0], t.y[0]), toScreen(t.x[1], t.y[1]), toScreen(t.x[2], t.y[2]) };
                        ID2D1PathGeometry* geo = nullptr;
                        d2dFactory->CreatePathGeometry(&geo);
                        ID2D1GeometrySink* sink = nullptr;
                        geo->Open(&sink);
                        sink->BeginFigure(pts[0], D2D1_FIGURE_BEGIN_FILLED);
                        sink->AddLines(pts + 1, 2);
                        sink->EndFigure(D2D1_FIGURE_END_CLOSED);
                        sink->Close();
                        sink->Release();
                        d2d->FillGeometry(geo, t.cur ? brCurFill : brFill);
                        d2d->DrawGeometry(geo, t.cur ? brCurEdge : brEdge, t.cur ? 3.2f : 1.8f);
                        geo->Release();

                        float mx = (pts[0].x + pts[1].x + pts[2].x) / 3.0f;
                        float my = (pts[0].y + pts[1].y + pts[2].y) / 3.0f;
                        D2D1_ELLIPSE el = D2D1::Ellipse(D2D1::Point2F(mx, my), 15.0f, 15.0f);
                        d2d->FillEllipse(el, brBadge);
                        d2d->DrawEllipse(el, t.cur ? brCurEdge : brEdge, 1.5f);
                        wchar_t nbuf[16];
                        swprintf(nbuf, 16, L"%d", t.n);
                        d2d->DrawText(nbuf, (UINT32)wcslen(nbuf), tfNum, D2D1::RectF(mx - 18, my - 14, mx + 18, my + 14), brText);

                        for (int e = 0; e < 3; e++) {
                            int ne = (e + 1) % 3;
                            float ex = (pts[e].x + pts[ne].x) * 0.5f;
                            float ey = (pts[e].y + pts[ne].y) * 0.5f;
                            if (t.len[e] > 0.01f) {
                                wchar_t lbuf[16];
                                swprintf(lbuf, 16, L"%.2f", t.len[e]);
                                d2d->DrawText(lbuf, (UINT32)wcslen(lbuf), tfDim, D2D1::RectF(ex - 36, ey - 12, ex + 36, ey + 12), t.cur ? brCurEdge : brHud);
                            }
                        }
                    }
                }

                wchar_t hud[128];
                swprintf(hud, 128, L"DirectX 11 / Direct2D GPU  |  %d個  |  %.2f m\u00B2", triCount, area);
                d2d->DrawText(hud, (UINT32)wcslen(hud), tfHud, D2D1::RectF(28, 22, (float)W - 28, 70), brText);

                d2d->EndDraw();
                d3dCtx->Flush();

                char wire[512];
                snprintf(wire, sizeof(wire), "SET_TAB_SURFACE|id=%s|right|520|%lu|%s|%s",
                         tab_id.c_str(), (unsigned long)pid, handleHex, captionB64.c_str());
                std::string resp;
                send_pipe_cmd(pipe_path, wire, resp);
                printf("PRESENT ver=%lld tri=%d area=%.2f -> %s", ver, triCount, area, resp.c_str());
                fflush(stdout);
            }
        }
        Sleep(120);
    }
    return 0;
}
