# TrajectoryMap - a MeteoInfoMap plugin for HYSPLIT trajectory and dispersion analysis
# Copyright (C) 2026 Shahidul Islam <shahidccr@gmail.com>
#
# This program is free software: you can redistribute it and/or modify it under the terms of the
# GNU Lesser General Public License as published by the Free Software Foundation, either version 3
# of the License, or (at your option) any later version.
#
# This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
# even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
# Lesser General Public License for more details.
#
# You should have received a copy of the GNU Lesser General Public License along with this program.
# If not, see <https://www.gnu.org/licenses/>.

# Switches the launcher made by jpackage to UTF-8 file names. Without it Windows cannot start the
# program from a folder whose name has letters outside the language of the computer (such as Bangla).
# Needs Windows 10 version 1903 or later; older versions ignore the setting.
# Use: powershell -NoProfile -ExecutionPolicy Bypass -File tools/exe_utf8.ps1 target/dist/TrajectoryMap/TrajectoryMap.exe
param([Parameter(Mandatory)][string]$Exe)
$ErrorActionPreference = 'Stop'
Add-Type @'
using System;
using System.ComponentModel;
using System.Runtime.InteropServices;
using System.Text;
public static class ExeManifest {
    [DllImport("kernel32", CharSet = CharSet.Unicode, SetLastError = true)] static extern IntPtr LoadLibraryEx(string file, IntPtr h, uint flags);
    [DllImport("kernel32", SetLastError = true)] static extern IntPtr FindResource(IntPtr m, IntPtr name, IntPtr type);
    [DllImport("kernel32", SetLastError = true)] static extern IntPtr LoadResource(IntPtr m, IntPtr r);
    [DllImport("kernel32")] static extern IntPtr LockResource(IntPtr r);
    [DllImport("kernel32")] static extern uint SizeofResource(IntPtr m, IntPtr r);
    [DllImport("kernel32")] static extern bool FreeLibrary(IntPtr m);
    [DllImport("kernel32", CharSet = CharSet.Unicode, SetLastError = true)] static extern IntPtr BeginUpdateResource(string file, bool delete);
    [DllImport("kernel32", SetLastError = true)] static extern bool UpdateResource(IntPtr h, IntPtr type, IntPtr name, ushort lang, byte[] data, uint size);
    [DllImport("kernel32", SetLastError = true)] static extern bool EndUpdateResource(IntPtr h, bool discard);
    static readonly IntPtr One = (IntPtr) 1, Manifest = (IntPtr) 24;
    public static string Read(string exe) {
        IntPtr m = LoadLibraryEx(exe, IntPtr.Zero, 2);
        if (m == IntPtr.Zero) throw new Win32Exception();
        try {
            IntPtr r = FindResource(m, One, Manifest);
            if (r == IntPtr.Zero) throw new Win32Exception();
            byte[] b = new byte[SizeofResource(m, r)];
            Marshal.Copy(LockResource(LoadResource(m, r)), b, 0, b.Length);
            return Encoding.UTF8.GetString(b);
        } finally { FreeLibrary(m); }
    }
    public static void Write(string exe, string xml, ushort lang) {
        byte[] b = new UTF8Encoding(false).GetBytes(xml);
        IntPtr h = BeginUpdateResource(exe, false);
        if (h == IntPtr.Zero) throw new Win32Exception();
        if (!UpdateResource(h, Manifest, One, lang, b, (uint) b.Length) || !EndUpdateResource(h, false)) throw new Win32Exception();
    }
}
'@
$Exe = (Resolve-Path -LiteralPath $Exe).ProviderPath
$xml = [ExeManifest]::Read($Exe)
if ($xml -notmatch 'activeCodePage') {
    $at = '</asmv3:windowsSettings>'
    if (-not $xml.Contains($at)) { throw 'The manifest of the launcher has no windowsSettings.' }
    $new = $xml.Replace($at, '<activeCodePage xmlns="http://schemas.microsoft.com/SMI/2019/WindowsSettings">UTF-8</activeCodePage>' + $at)
    (Get-Item -LiteralPath $Exe).IsReadOnly = $false
    [ExeManifest]::Write($Exe, $new, 1033)
}
if ([ExeManifest]::Read($Exe) -notmatch 'activeCodePage') { throw 'The manifest was not changed.' }
"UTF-8 file names switched on in $(Split-Path -Leaf $Exe)"
