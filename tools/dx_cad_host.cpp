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
    int pn;
    int side;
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
        if (sscanf(p, "{\"n\":%d,\"cur\":%*[a-z],\"pn\":%d,\"side\":%d,\"p0\":[%f,%f],\"p1\":[%f,%f],\"p2\":[%f,%f],\"l\":[%f,%f,%f]}",
                   &t.n, &t.pn, &t.side, &t.x[0], &t.y[0], &t.x[1], &t.y[1], &t.x[2], &t.y[2], &t.len[0], &t.len[1], &t.len[2]) == 12) {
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

    const UINT W = 1080, H = 2160;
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
    if (FAILED(d3d->CreateTexture2D(&td, NULL, &tex))) return 3;

    IDXGIResource* dxgiRes = nullptr;
    HANDLE sharedHandle = NULL;
    if (FAILED(tex->QueryInterface(__uuidof(IDXGIResource), (void**)&dxgiRes)) ||
        FAILED(dxgiRes->GetSharedHandle(&sharedHandle))) return 4;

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
    IDWriteTextFormat *tfTitle = nullptr, *tfCell = nullptr, *tfDim = nullptr, *tfNum = nullptr, *tfFab = nullptr;
    dw->CreateTextFormat(L"Yu Gothic UI", NULL, DWRITE_FONT_WEIGHT_SEMI_BOLD, DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_STRETCH_NORMAL, 30.0f, L"ja-jp", &tfTitle);
    dw->CreateTextFormat(L"Yu Gothic UI", NULL, DWRITE_FONT_WEIGHT_NORMAL, DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_STRETCH_NORMAL, 24.0f, L"ja-jp", &tfCell);
    dw->CreateTextFormat(L"Segoe UI", NULL, DWRITE_FONT_WEIGHT_SEMI_BOLD, DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_STRETCH_NORMAL, 22.0f, L"en-us", &tfDim);
    dw->CreateTextFormat(L"Segoe UI", NULL, DWRITE_FONT_WEIGHT_BOLD, DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_STRETCH_NORMAL, 20.0f, L"en-us", &tfNum);
    dw->CreateTextFormat(L"Yu Gothic UI", NULL, DWRITE_FONT_WEIGHT_BOLD, DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_STRETCH_NORMAL, 20.0f, L"ja-jp", &tfFab);
    tfCell->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_CENTER); tfCell->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);
    tfNum->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_CENTER);  tfNum->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);
    tfDim->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_CENTER);  tfDim->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);
    tfFab->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_CENTER);  tfFab->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);

    ID2D1SolidColorBrush *brFill = nullptr, *brCurFill = nullptr, *brEdge = nullptr, *brCurEdge = nullptr;
    ID2D1SolidColorBrush *brWhite = nullptr, *brDark = nullptr, *brTableBg = nullptr, *brTableLine = nullptr;
    ID2D1SolidColorBrush *brNumBg = nullptr, *brNumRing = nullptr, *brFabBg = nullptr, *brFabBlue = nullptr, *brFabGreen = nullptr, *brFabRed = nullptr;
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x264978, 0.90f), &brFill);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x2E5B96, 0.95f), &brCurFill);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x7AB0EB, 0.95f), &brEdge);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0xFACC15, 1.0f), &brCurEdge);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0xFFFFFF, 1.0f), &brWhite);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x111827, 1.0f), &brDark);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0xF3F4F6, 1.0f), &brTableBg);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x9CA3AF, 1.0f), &brTableLine);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x1D4ED8, 0.92f), &brNumBg);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x93C5FD, 1.0f), &brNumRing);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x1F242D, 0.92f), &brFabBg);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x60A5FA, 0.95f), &brFabBlue);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0x86EFAC, 0.95f), &brFabGreen);
    d2d->CreateSolidColorBrush(D2D1::ColorF(0xEF4444, 0.95f), &brFabRed);

    DWORD pid = GetCurrentProcessId();
    char handleHex[32];
    snprintf(handleHex, sizeof(handleHex), "0x%llX", (unsigned long long)(uintptr_t)sharedHandle);
    std::string captionB64 = base64_encode("TriangleList DirectX 11 AppView");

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
                d2d->Clear(D2D1::ColorF(0x000000, 1.0f));

                // 1. Top App Bar
                d2d->FillRectangle(D2D1::RectF(0, 0, (float)W, 84), brDark);
                wchar_t titleBuf[160];
                swprintf(titleBuf, 160, L"TriangleList  |  %d個  |  %.2f m\u00B2  (DX11)", triCount, area);
                d2d->DrawText(titleBuf, (UINT32)wcslen(titleBuf), tfTitle, D2D1::RectF(24, 20, (float)W - 24, 72), brWhite);

                // 2. 2-Row Input Table (y = 84..284)
                const float ty0 = 84.0f, rh = 48.0f;
                d2d->FillRectangle(D2D1::RectF(0, ty0, (float)W, ty0 + rh * 4 + 8), brTableBg);
                const float cols[8] = {0, 80, 260, 440, 620, 800, 940, (float)W};
                const wchar_t* hdrs[7] = {L"", L"測点", L"辺A", L"辺B", L"辺C", L"親", L"接"};

                // Route bar
                d2d->DrawRectangle(D2D1::RectF(0, ty0, (float)W, ty0 + rh), brTableLine, 1.5f);
                d2d->DrawText(L"新規路線", 4, tfCell, D2D1::RectF(0, ty0, (float)W, ty0 + rh), brDark);

                // Header row
                float hy = ty0 + rh;
                for (int c = 0; c < 7; c++) {
                    d2d->DrawRectangle(D2D1::RectF(cols[c], hy, cols[c + 1], hy + rh), brTableLine, 1.0f);
                    d2d->DrawText(hdrs[c], (UINT32)wcslen(hdrs[c]), tfCell, D2D1::RectF(cols[c], hy, cols[c + 1], hy + rh), brDark);
                }

                // Current row + Next row
                Tri curTri{};
                bool hasCur = false;
                for (const auto& t : tris) if (t.cur) { curTri = t; hasCur = true; break; }
                if (!hasCur && !tris.empty()) { curTri = tris.back(); hasCur = true; }

                float r1y = hy + rh;
                float r2y = r1y + rh;
                for (int c = 0; c < 7; c++) {
                    d2d->DrawRectangle(D2D1::RectF(cols[c], r1y, cols[c + 1], r1y + rh), brTableLine, 1.0f);
                    d2d->DrawRectangle(D2D1::RectF(cols[c], r2y, cols[c + 1], r2y + rh), brTableLine, 1.0f);
                }
                if (hasCur) {
                    wchar_t cbuf[32];
                    swprintf(cbuf, 32, L"%d", curTri.n);
                    d2d->DrawText(cbuf, (UINT32)wcslen(cbuf), tfCell, D2D1::RectF(cols[0], r1y, cols[1], r1y + rh), brDark);
                    for (int k = 0; k < 3; k++) {
                        swprintf(cbuf, 32, L"%.2f", curTri.len[k]);
                        d2d->DrawText(cbuf, (UINT32)wcslen(cbuf), tfCell, D2D1::RectF(cols[2 + k], r1y, cols[3 + k], r1y + rh), brDark);
                    }
                    if (curTri.pn > 0) {
                        swprintf(cbuf, 32, L"%d", curTri.pn);
                        d2d->DrawText(cbuf, (UINT32)wcslen(cbuf), tfCell, D2D1::RectF(cols[5], r1y, cols[6], r1y + rh), brDark);
                    }
                    const wchar_t* sstr = (curTri.side == 2 || curTri.side == 5 || curTri.side == 6) ? L"C" : ((curTri.side > 0) ? L"B" : L"-");
                    d2d->DrawText(sstr, (UINT32)wcslen(sstr), tfCell, D2D1::RectF(cols[6], r1y, cols[7], r1y + rh), brDark);

                    swprintf(cbuf, 32, L"%d", triCount + 1);
                    d2d->DrawText(cbuf, (UINT32)wcslen(cbuf), tfCell, D2D1::RectF(cols[0], r2y, cols[1], r2y + rh), brDark);
                    swprintf(cbuf, 32, L"%d", curTri.n);
                    d2d->DrawText(cbuf, (UINT32)wcslen(cbuf), tfCell, D2D1::RectF(cols[5], r2y, cols[6], r2y + rh), brDark);
                    d2d->DrawText(L"-", 1, tfCell, D2D1::RectF(cols[6], r2y, cols[7], r2y + rh), brDark);
                }

                // 3. CAD Canvas (fit inside FAB safe-area: x=[140..940], y=[410..2080])
                const float safeL = 140.0f, safeR = (float)W - 140.0f, safeT = 420.0f, safeB = (float)H - 80.0f;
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
                    float scale = fminf((safeR - safeL) / spanX, (safeB - safeT) / spanY);
                    float cx = (minX + maxX) * 0.5f;
                    float cy = (minY + maxY) * 0.5f;
                    float ox = (safeL + safeR) * 0.5f;
                    float oy = (safeT + safeB) * 0.5f;
                    auto toScreen = [&](float wx, float wy) -> D2D1_POINT_2F {
                        return D2D1::Point2F(ox + (wx - cx) * scale, oy + (wy - cy) * scale);
                    };

                    // First pass: fills & edges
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
                        d2d->DrawGeometry(geo, t.cur ? brCurEdge : brEdge, t.cur ? 3.2f : 1.6f);
                        geo->Release();
                    }

                    // Second pass: rotated upright edge labels & incenter badges
                    for (const auto& t : tris) {
                        D2D1_POINT_2F pts[3] = { toScreen(t.x[0], t.y[0]), toScreen(t.x[1], t.y[1]), toScreen(t.x[2], t.y[2]) };
                        // Incenter for badge placement
                        auto dist = [](D2D1_POINT_2F p, D2D1_POINT_2F q) { return hypotf(q.x - p.x, q.y - p.y); };
                        float e0 = dist(pts[1], pts[2]), e1 = dist(pts[2], pts[0]), e2 = dist(pts[0], pts[1]);
                        float perim = fmaxf(e0 + e1 + e2, 1.0f);
                        float ix = (e0 * pts[0].x + e1 * pts[1].x + e2 * pts[2].x) / perim;
                        float iy = (e0 * pts[0].y + e1 * pts[1].y + e2 * pts[2].y) / perim;

                        D2D1_ELLIPSE el = D2D1::Ellipse(D2D1::Point2F(ix, iy), 17.0f, 17.0f);
                        d2d->FillEllipse(el, brNumBg);
                        d2d->DrawEllipse(el, t.cur ? brCurEdge : brNumRing, t.cur ? 2.5f : 1.5f);
                        if (t.cur) {
                            d2d->DrawEllipse(D2D1::Ellipse(D2D1::Point2F(ix, iy), 22.0f, 22.0f), brCurEdge, 1.5f);
                        }
                        wchar_t nbuf[16];
                        swprintf(nbuf, 16, L"%d", t.n);
                        d2d->DrawText(nbuf, (UINT32)wcslen(nbuf), tfNum, D2D1::RectF(ix - 20, iy - 15, ix + 20, iy + 15), brWhite);

                        for (int e = 0; e < 3; e++) {
                            int ne = (e + 1) % 3;
                            float pxLen = dist(pts[e], pts[ne]);
                            if (t.len[e] <= 0.01f || pxLen < 34.0f) continue;
                            float dx = pts[ne].x - pts[e].x;
                            float dy = pts[ne].y - pts[e].y;
                            float deg = atan2f(dy, dx) * 180.0f / 3.14159265f;
                            if (deg > 90.0f) deg -= 180.0f;
                            if (deg < -90.0f) deg += 180.0f;
                            // Offset slightly toward incenter or outward
                            float nx = -dy / pxLen, ny = dx / pxLen;
                            float dotIn = nx * (ix - pts[e].x) + ny * (iy - pts[e].y);
                            float dir = (dotIn > 0) ? 1.0f : -1.0f;
                            float ex = (pts[e].x + pts[ne].x) * 0.5f + nx * dir * 13.0f;
                            float ey = (pts[e].y + pts[ne].y) * 0.5f + ny * dir * 13.0f;

                            wchar_t lbuf[24];
                            if (t.cur && e == 1) swprintf(lbuf, 24, L"%.2f B", t.len[e]);
                            else if (t.cur && e == 2) swprintf(lbuf, 24, L"%.2f C", t.len[e]);
                            else swprintf(lbuf, 24, L"%.2f", t.len[e]);

                            d2d->SetTransform(D2D1::Matrix3x2F::Rotation(deg, D2D1::Point2F(ex, ey)));
                            d2d->DrawText(lbuf, (UINT32)wcslen(lbuf), tfDim, D2D1::RectF(ex - 48, ey - 14, ex + 48, ey + 14), t.cur ? brCurEdge : brWhite);
                            d2d->SetTransform(D2D1::Matrix3x2F::Identity());
                        }
                    }
                }

                // 4. App FAB Overlay (matching Android button positions)
                auto drawFab = [&](float cx, float cy, ID2D1SolidColorBrush* fill, const wchar_t* label, ID2D1SolidColorBrush* fg) {
                    D2D1_ELLIPSE e = D2D1::Ellipse(D2D1::Point2F(cx, cy), 42.0f, 42.0f);
                    d2d->FillEllipse(e, fill);
                    d2d->DrawEllipse(e, brTableLine, 1.2f);
                    d2d->DrawText(label, (UINT32)wcslen(label), tfFab, D2D1::RectF(cx - 40, cy - 20, cx + 40, cy + 20), fg);
                };
                // Top row (y=340)
                drawFab(90, 340, brFabBlue, L"⌖", brDark);
                drawFab(250, 340, brFabBg, L"⟲", brCurEdge);
                drawFab(400, 340, brFabBg, L"⟳", brCurEdge);
                drawFab(660, 340, brFabBg, L"B", brWhite);
                drawFab(810, 340, brFabBg, L"C", brCurEdge);
                drawFab(985, 340, brFabGreen, L"✎", brDark);
                // Left column
                const wchar_t* leftFabs[6] = {L"▲", L"▼", L"共有", L"A+", L"A-", L"XLS"};
                for (int i = 0; i < 6; i++) drawFab(90, 465.0f + i * 125.0f, i == 2 ? brFabGreen : brFabBg, leftFabs[i], i == 2 ? brDark : brWhite);
                // Right column
                const wchar_t* rightFabs[7] = {L"↩", L"▲2", L"▼2", L"FLG", L"控", L"⇅", L"×"};
                for (int i = 0; i < 7; i++) drawFab(985, 465.0f + i * 125.0f, i == 0 ? brFabGreen : brFabBg, rightFabs[i], i == 0 ? brDark : (i == 4 ? brFabRed : brWhite));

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
