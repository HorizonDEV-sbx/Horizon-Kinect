/* Horizon Kinect.exe: avvia l'app Java con il runtime incluso (runtime\bin\javaw.exe, app\horizon-kinect.jar). */
#include <windows.h>
#include <stdio.h>
#include <wchar.h>

int WINAPI wWinMain(HINSTANCE inst, HINSTANCE prev, PWSTR cmd, int show) {
    wchar_t dir[4096], exe[4200], line[8800];
    DWORD n = GetModuleFileNameW(NULL, dir, 4096);
    if (n == 0 || n >= 4096) return 1;
    wchar_t *slash = wcsrchr(dir, L'\\');
    if (slash) *slash = 0;
    _snwprintf(exe, 4200, L"%ls\\runtime\\bin\\javaw.exe", dir);
    _snwprintf(line, 8800, L"\"%ls\" -Dsun.java2d.d3d=true -jar \"%ls\\app\\horizon-kinect.jar\"", exe, dir);
    exe[4199] = 0; line[8799] = 0;
    STARTUPINFOW si;
    PROCESS_INFORMATION pi;
    ZeroMemory(&si, sizeof si);
    si.cb = sizeof si;
    if (!CreateProcessW(exe, line, NULL, NULL, FALSE, 0, NULL, dir, &si, &pi)) {
        MessageBoxW(NULL, L"Impossibile avviare Horizon Kinect: estrai tutta la cartella dallo zip e riprova.",
                    L"Horizon Kinect", MB_ICONERROR | MB_OK);
        return 1;
    }
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);
    return 0;
}
