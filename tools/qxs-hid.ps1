param(
    [string]$Match = "",          # substring of the instance id / name to work on
    [int]$ReportId = 0,           # feature report id
    [int]$FeatureLen = 0,         # 0 = take it from the device caps
    [switch]$Dump,               # read the feature reports (the key assignment lives there)
    [switch]$WriteReport,        # write a feature report
    [string]$Bytes = ""          # payload for -WriteReport, hex without spaces
)

# The HID device path in Windows is the device instance id, in lower case, with the `\\.\`
# prefix (the standard \\HidD_GetFeature / HidD_SetFeature handle name). So we enumerate the
# instances with Get-PnpDevice and build the paths, no SetupAPI marshalling.
$src = @'
using System;
using System.Runtime.InteropServices;
using System.Text;

public static class HidTool {
    [DllImport("hid.dll")] static extern bool HidD_GetPreparsedData(IntPtr h, out IntPtr p);
    [DllImport("hid.dll")] static extern int HidP_GetCaps(IntPtr p, out CAPS c);
    [DllImport("hid.dll")] static extern bool HidD_GetFeature(IntPtr h, byte[] b, int l);
    [DllImport("hid.dll")] static extern bool HidD_SetFeature(IntPtr h, byte[] b, int l);
    [DllImport("kernel32.dll", CharSet=CharSet.Auto)]
    static extern IntPtr CreateFile(string name, int access, int share, IntPtr sec, int disp, int flags, IntPtr attrs);
    [DllImport("kernel32.dll")] static extern bool CloseHandle(IntPtr h);
    [DllImport("hid.dll")] static extern bool HidD_GetReportDescriptor(IntPtr h, byte[] b, int l);

    [StructLayout(LayoutKind.Sequential)]
    public struct CAPS {
        public ushort UsagePage, Usage;
        public ushort InputReportByteLength, OutputReportByteLength, FeatureReportByteLength;
        [MarshalAs(UnmanagedType.ByValArray, SizeConst=17)] public ushort[] Reserved;
        public ushort NumberLinkCollectionNodes, NumberInputButtonHandles, NumberInputHandles;
        public ushort NumberOutputDataIndices, NumberFeatureDataIndices;
    }

    static IntPtr Open(string path) {
        var h = CreateFile(path, unchecked((int)0xC0000000), 3, IntPtr.Zero, 3, 0x80, IntPtr.Zero);
        return h == new IntPtr(-1) ? IntPtr.Zero : h;
    }

    static string Hex(byte[] b) {
        var sb = new StringBuilder();
        foreach (var x in b) sb.Append(x.ToString("X2"));
        return sb.ToString();
    }

    public static string Caps(string path) {
        var h = Open(path);
        if (h == IntPtr.Zero) return "open failed";
        IntPtr p;
        if (!HidD_GetPreparsedData(h, out p)) { CloseHandle(h); return "no parsed data"; }
        CAPS c;
        HidP_GetCaps(p, out c);
        string r = "usagePage=" + c.UsagePage + " usage=" + c.Usage +
            " in=" + c.InputReportByteLength + " out=" + c.OutputReportByteLength +
            " feature=" + c.FeatureReportByteLength + " featureIndices=" + c.NumberFeatureDataIndices;
        CloseHandle(h);
        return r;
    }

    public static string Descriptor(string path, int len) {
        var h = Open(path);
        if (h == IntPtr.Zero) return "open failed";
        var buf = new byte[len];
        bool ok = HidD_GetReportDescriptor(h, buf, len);
        CloseHandle(h);
        return "ok=" + ok + " descriptor=" + Hex(buf);
    }

    public static string DumpFeature(string path, int id, int len) {
        var h = Open(path);
        if (h == IntPtr.Zero) return "open failed";
        var buf = new byte[len];
        buf[0] = (byte)id;
        bool ok = HidD_GetFeature(h, buf, len);
        CloseHandle(h);
        return "id=" + id + " len=" + len + " ok=" + ok + " bytes=" + Hex(buf);
    }

    public static string WriteFeature(string path, int id, int len, byte[] payload) {
        var h = Open(path);
        if (h == IntPtr.Zero) return "open failed";
        var buf = new byte[len];
        buf[0] = (byte)id;
        for (int i = 0; i < payload.Length && i + 1 < len; i++) buf[i + 1] = payload[i];
        bool ok = HidD_SetFeature(h, buf, len);
        CloseHandle(h);
        return "set id=" + id + " len=" + len + " ok=" + ok;
    }
}
'@
Add-Type -TypeDefinition $src -Language CSharp

$devs = Get-PnpDevice -PresentOnly -Class 'Keyboard', 'HIDClass' -ErrorAction SilentlyContinue
$paths = @{}
foreach ($d in $devs) {
    $p = "\\.\$($d.InstanceId.ToLower())"
    $paths[$p] = $d.FriendlyName
}

$sel = $paths.Keys
if ($Match) { $sel = $sel | Where-Object { $_.ToLower().Contains($Match.ToLower()) } }

"== rutas HID =="
foreach ($p in $sel) { "$($paths[$p]) | $p" }

foreach ($p in $sel) {
    $name = $paths[$p]
    if ($Dump) {
        "== caps de $name =="
        [HidTool]::Caps($p)
        $len = $FeatureLen
        if ($len -eq 0) {
            $caps = [HidTool]::Caps($p)
            $m = [regex]::Match($caps, 'feature=(\d+)')
            if ($m.Success) { $len = [int]$m.Groups[1].Value }
        }
        if ($len -gt 0) {
            for ($id = 0; $id -le 8; $id++) {
                [HidTool]::DumpFeature($p, $id, $len)
            }
        }
    }
    if ($WriteReport) {
        $payload = New-Object byte[] ($Bytes.Length / 2)
        for ($i = 0; $i -lt $payload.Length; $i++) { $payload[$i] = [Convert]::ToByte($Bytes.Substring($i * 2, 2), 16) }
        $len = $FeatureLen
        if ($len -eq 0) {
            $caps = [HidTool]::Caps($p)
            $m = [regex]::Match($caps, 'feature=(\d+)')
            if ($m.Success) { $len = [int]$m.Groups[1].Value }
        }
        "[$name] " + [HidTool]::WriteFeature($p, $ReportId, $len, $payload)
    }
}
