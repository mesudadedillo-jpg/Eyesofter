# Instala EYESOFTER en este equipo como un programa normal de Windows.
# Se ejecuta desde INSTALAR_EYESOFTER.bat (doble clic). NO necesita administrador.
#
# Que hace:
#   1. Copia release\EYESOFTER a %LOCALAPPDATA%\Programs\EYESOFTER
#      (la carpeta estandar de Windows para programas instalados por usuario).
#   2. Crea el acceso directo "EYESOFTER" en el Escritorio y en el menu Inicio.
#   3. Registra el programa en "Configuracion > Aplicaciones > Aplicaciones instaladas"
#      para poder desinstalarlo desde ahi.
#
# Por que el acceso directo no abre EYESOFTER.exe:
#   Si el "Control inteligente de aplicaciones" (Smart App Control) de Windows esta
#   activado, bloquea los .exe recien compilados que no estan firmados digitalmente,
#   como EYESOFTER.exe. Por eso, en ese caso, el acceso directo abre la app con
#   javaw.exe del JDK instalado (firmado por su fabricante) -- igual que hace
#   INICIAR_EYESOFTER.bat, pero sin la ventana negra de consola.
#
# Los datos (base local, agenda, configuracion, .env) viven en %USERPROFILE%\.eyesofter,
# fuera de la carpeta del programa: reinstalar o desinstalar NO los borra.

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Herramientas.ps1')   # trae Get-EyesofterJdk y $script:RaizEyesofter

$raiz     = $script:RaizEyesofter
$origen   = Join-Path $raiz 'release\EYESOFTER'
$destino  = Join-Path $env:LOCALAPPDATA 'Programs\EYESOFTER'
$icono    = Join-Path $raiz 'src\main\resources\img\eyesofter.ico'
$claveDesinstalar = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\EYESOFTER'

Write-Host '============================================' -ForegroundColor Green
Write-Host ' EYESOFTER - Instalacion en este equipo'      -ForegroundColor Green
Write-Host '============================================' -ForegroundColor Green

# --- 1. Comprobar que la app ya este compilada --------------------------------
if (-not (Test-Path (Join-Path $origen 'app\eyesofter-app.jar'))) {
    throw "No existe la app compilada en $origen. Ejecute primero INSTALAR_REQUISITOS.bat o EMPAQUETAR_EYESOFTER.ps1."
}

# --- 2. Copiar la carpeta del programa ----------------------------------------
Write-Host "==> Copiando programa a $destino" -ForegroundColor Cyan
# robocopy /MIR deja el destino identico al origen (agrega, actualiza y quita archivos viejos).
# /XF excluye archivos de datos por si alguna version antigua los dejo en la carpeta del programa.
& robocopy.exe $origen $destino /MIR /NFL /NDL /NJH /NJS /NP `
    /XF eyesofter_local.db* citas_agenda.json eyesofter_config.properties .env | Out-Null
# robocopy devuelve 0-7 cuando todo salio bien y 8 o mas cuando hubo errores.
if ($LASTEXITCODE -ge 8) { throw "robocopy no pudo copiar los archivos (codigo $LASTEXITCODE)." }
if (Test-Path $icono) { Copy-Item $icono (Join-Path $destino 'eyesofter.ico') -Force }
$iconoInstalado = Join-Path $destino 'eyesofter.ico'
if (-not (Test-Path $iconoInstalado)) { $iconoInstalado = Join-Path $destino 'EYESOFTER.exe' }

# --- 3. Decidir con que se abre la app ----------------------------------------
# VerifiedAndReputablePolicyState: 0 = apagado, 1 = activado, 2 = evaluacion.
$sac = 0
try {
    $sac = (Get-ItemProperty 'HKLM:\SYSTEM\CurrentControlSet\Control\CI\Policy' -Name VerifiedAndReputablePolicyState -ErrorAction Stop).VerifiedAndReputablePolicyState
} catch { $sac = 0 }

if ($sac -eq 0) {
    # Sin Smart App Control: se usa el ejecutable propio (no necesita Java instalado).
    $programa   = Join-Path $destino 'EYESOFTER.exe'
    $argumentos = ''
    Write-Host '    Se abrira con EYESOFTER.exe' -ForegroundColor Green
} else {
    $jdk = Get-EyesofterJdk
    if (-not $jdk) { throw 'Smart App Control esta activo y no se encontro un JDK 17+. Ejecute INSTALAR_REQUISITOS.bat.' }
    $programa = Join-Path $jdk 'bin\javaw.exe'   # javaw = Java sin ventana de consola
    # Mismos argumentos que INICIAR_EYESOFTER.bat: JavaFX como modulos + jars de la app.
    $argumentos = '--module-path "{0}\javafx" --add-modules javafx.controls,javafx.fxml -Dfile.encoding=UTF-8 -cp "{0}\app\*" com.eyesofter.MainApp' -f $destino
    Write-Host "    Smart App Control activo: se abrira con $programa" -ForegroundColor Yellow
}

# --- 4. Accesos directos (Escritorio y menu Inicio) ---------------------------
function New-AccesoDirecto([string] $ruta) {
    # WScript.Shell es el componente de Windows que sabe crear archivos .lnk
    $shell = New-Object -ComObject WScript.Shell
    $lnk = $shell.CreateShortcut($ruta)
    $lnk.TargetPath       = $programa
    $lnk.Arguments        = $argumentos
    $lnk.WorkingDirectory = $destino        # la app busca modelos relativos a esta carpeta
    $lnk.IconLocation     = "$iconoInstalado,0"
    $lnk.Description      = 'EYESOFTER - Tamizaje visual'
    $lnk.Save()
}
Write-Host '==> Creando accesos directos' -ForegroundColor Cyan
$escritorio = [Environment]::GetFolderPath('Desktop')   # respeta OneDrive si el Escritorio esta ahi
$menuInicio = Join-Path ([Environment]::GetFolderPath('Programs')) 'EYESOFTER.lnk'
New-AccesoDirecto (Join-Path $escritorio 'EYESOFTER.lnk')
New-AccesoDirecto $menuInicio
Write-Host "    Escritorio:  $escritorio\EYESOFTER.lnk"
Write-Host "    Menu Inicio: $menuInicio"

# --- 5. Desinstalador ---------------------------------------------------------
# Se copia el script de desinstalacion dentro de la carpeta instalada para que
# funcione aunque se borre o mueva la carpeta del proyecto.
Copy-Item (Join-Path $PSScriptRoot 'Desinstalar-EYESOFTER.ps1') (Join-Path $destino 'Desinstalar-EYESOFTER.ps1') -Force
$version = (Get-Item (Join-Path $origen 'app\eyesofter-app.jar')).LastWriteTime.ToString('yyyy.MM.dd')
New-Item -Path $claveDesinstalar -Force | Out-Null
$valores = @{
    DisplayName     = 'EYESOFTER'
    DisplayVersion  = $version
    Publisher       = 'Equipo EYESOFTER - UPT'
    DisplayIcon     = $iconoInstalado
    InstallLocation = $destino
    UninstallString = "powershell.exe -NoProfile -ExecutionPolicy Bypass -File `"$destino\Desinstalar-EYESOFTER.ps1`""
}
foreach ($k in $valores.Keys) { Set-ItemProperty -Path $claveDesinstalar -Name $k -Value $valores[$k] }
Set-ItemProperty -Path $claveDesinstalar -Name NoModify -Value 1 -Type DWord
Set-ItemProperty -Path $claveDesinstalar -Name NoRepair -Value 1 -Type DWord
$tamanoKb = [int]((Get-ChildItem $destino -Recurse -File | Measure-Object Length -Sum).Sum / 1KB)
Set-ItemProperty -Path $claveDesinstalar -Name EstimatedSize -Value $tamanoKb -Type DWord

Write-Host ''
Write-Host '============================================' -ForegroundColor Green
Write-Host ' Listo. Abra EYESOFTER desde el Escritorio'   -ForegroundColor Green
Write-Host ' o desde el menu Inicio.'                      -ForegroundColor Green
Write-Host '============================================' -ForegroundColor Green
