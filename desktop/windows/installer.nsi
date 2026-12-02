; Installer di Horizon Kinect per Windows (NSIS): makensis -DVER=x.y.z -DSRC=cartella -DOUT=file.exe installer.nsi
; Installa per l'utente corrente (senza permessi di amministratore) in %LOCALAPPDATA%\Programs\Horizon Kinect,
; con collegamenti nel menu Start e sul desktop e la voce in "App installate" per disinstallare.
Unicode true
SetCompressor /SOLID lzma
!include "MUI2.nsh"

Name "Horizon Kinect"
OutFile "${OUT}"
InstallDir "$LOCALAPPDATA\Programs\Horizon Kinect"
RequestExecutionLevel user
BrandingText "Horizon OS"
VIProductVersion "${VER}.0"
VIAddVersionKey /LANG=1040 "ProductName" "Horizon Kinect"
VIAddVersionKey /LANG=1040 "FileDescription" "Installazione di Horizon Kinect"
VIAddVersionKey /LANG=1040 "FileVersion" "${VER}"
VIAddVersionKey /LANG=1040 "ProductVersion" "${VER}"
VIAddVersionKey /LANG=1040 "CompanyName" "Horizon OS"
VIAddVersionKey /LANG=1040 "LegalCopyright" "GPL-3.0, progetto Horizon OS"

!define MUI_ICON "${ICON}"
!define MUI_UNICON "${ICON}"
!define MUI_ABORTWARNING
!define MUI_WELCOMEPAGE_TITLE "Horizon Kinect ${VER}"
!define MUI_WELCOMEPAGE_TEXT "Usa lo schermo di questo computer come secondo schermo del PC con Horizon OS.$\r$\n$\r$\nJava è già incluso: non serve installare altro."
!define MUI_FINISHPAGE_RUN "$INSTDIR\Horizon Kinect.exe"
!define MUI_FINISHPAGE_RUN_TEXT "Apri Horizon Kinect"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "Italian"

!define UNINST "Software\Microsoft\Windows\CurrentVersion\Uninstall\HorizonKinect"

Section "Horizon Kinect"
  ; aggiornamento: si tolgono i file della versione precedente
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\app"
  SetOutPath "$INSTDIR"
  File /r "${SRC}\*"
  WriteUninstaller "$INSTDIR\Disinstalla.exe"
  CreateShortCut "$SMPROGRAMS\Horizon Kinect.lnk" "$INSTDIR\Horizon Kinect.exe"
  CreateShortCut "$DESKTOP\Horizon Kinect.lnk" "$INSTDIR\Horizon Kinect.exe"
  WriteRegStr HKCU "${UNINST}" "DisplayName" "Horizon Kinect"
  WriteRegStr HKCU "${UNINST}" "DisplayVersion" "${VER}"
  WriteRegStr HKCU "${UNINST}" "Publisher" "Horizon OS"
  WriteRegStr HKCU "${UNINST}" "DisplayIcon" "$INSTDIR\Horizon Kinect.exe"
  WriteRegStr HKCU "${UNINST}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${UNINST}" "URLInfoAbout" "https://github.com/HorizonDEV-sbx/Horizon-Kinect"
  WriteRegStr HKCU "${UNINST}" "UninstallString" '"$INSTDIR\Disinstalla.exe"'
  WriteRegDWORD HKCU "${UNINST}" "NoModify" 1
  WriteRegDWORD HKCU "${UNINST}" "NoRepair" 1
SectionEnd

Section "Uninstall"
  Delete "$SMPROGRAMS\Horizon Kinect.lnk"
  Delete "$DESKTOP\Horizon Kinect.lnk"
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\app"
  Delete "$INSTDIR\Horizon Kinect.exe"
  Delete "$INSTDIR\LEGGIMI.txt"
  Delete "$INSTDIR\Disinstalla.exe"
  RMDir "$INSTDIR"
  DeleteRegKey HKCU "${UNINST}"
SectionEnd
