# Desinstala EYESOFTER de este equipo (lo que puso Instalar-EYESOFTER.ps1).
# Se copia dentro de %LOCALAPPDATA%\Programs\EYESOFTER y Windows lo llama desde
# "Configuracion > Aplicaciones > Aplicaciones instaladas > EYESOFTER > Desinstalar".
#
# Quita: la carpeta del programa, los accesos directos y el registro en Aplicaciones.
# NO quita los datos en %USERPROFILE%\.eyesofter (base local, agenda, configuracion):
# si de verdad quiere borrarlos, eso se hace a mano.

$ErrorActionPreference = 'Continue'
$destino = Join-Path $env:LOCALAPPDATA 'Programs\EYESOFTER'

Add-Type -AssemblyName System.Windows.Forms
$r = [System.Windows.Forms.MessageBox]::Show(
    "Se quitara EYESOFTER de este equipo.`n`nLos datos en $env:USERPROFILE\.eyesofter se conservan.`n`nContinuar?",
    'Desinstalar EYESOFTER', 'YesNo', 'Question')
if ($r -ne 'Yes') { exit 0 }

Remove-Item (Join-Path ([Environment]::GetFolderPath('Desktop')) 'EYESOFTER.lnk') -Force -ErrorAction SilentlyContinue
Remove-Item (Join-Path ([Environment]::GetFolderPath('Programs')) 'EYESOFTER.lnk') -Force -ErrorAction SilentlyContinue
Remove-Item 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\EYESOFTER' -Recurse -Force -ErrorAction SilentlyContinue

# Este script vive dentro de la carpeta que se va a borrar, asi que el borrado se
# deja a un proceso aparte que espera 2 segundos a que este termine.
Set-Location $env:TEMP
Start-Process cmd.exe -WindowStyle Hidden -ArgumentList "/c timeout /t 2 /nobreak >nul & rmdir /s /q `"$destino`""

[System.Windows.Forms.MessageBox]::Show('EYESOFTER se desinstalo.', 'Desinstalar EYESOFTER') | Out-Null
