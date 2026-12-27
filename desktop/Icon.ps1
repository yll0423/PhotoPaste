Add-Type -AssemblyName System.Drawing
$bmp=[Drawing.Bitmap]::new(64,64)
$g=[Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode='AntiAlias'
$green=[Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#104B44'))
$lime=[Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#BCF592'))
$g.Clear([Drawing.Color]::Transparent)
function Add-RoundRect($brush,$x,$y,$w,$h,$d){
 $p=[Drawing.Drawing2D.GraphicsPath]::new()
 $p.AddArc($x,$y,$d,$d,180,90)
 $p.AddArc(($x+$w-$d),$y,$d,$d,270,90)
 $p.AddArc(($x+$w-$d),($y+$h-$d),$d,$d,0,90)
 $p.AddArc($x,($y+$h-$d),$d,$d,90,90)
 $p.CloseFigure()
 $g.FillPath($brush,$p); $p.Dispose()
}
Add-RoundRect $green 1 1 62 62 30
Add-RoundRect $lime 10 19 44 30 12
Add-RoundRect $lime 23 14 18 13 8
$g.FillEllipse($green,20,22,24,24)
$g.FillEllipse([Drawing.Brushes]::White,25,27,14,14)
$g.FillRectangle($green,45,23,5,3)
$ic=[Drawing.Icon]::FromHandle($bmp.GetHicon())
$f=[IO.File]::Create("$PSScriptRoot\camera.ico")
$ic.Save($f)
$f.Dispose();$ic.Dispose();$g.Dispose();$bmp.Dispose()
