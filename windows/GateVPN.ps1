Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
$ErrorActionPreference='Stop'
$root=$PSScriptRoot
$engine=Join-Path $root 'engine\openvpn.exe'
$form=New-Object Windows.Forms.Form
$form.Text='GateVPN Windows'
$form.Size=New-Object Drawing.Size(420,300)
$button=New-Object Windows.Forms.Button
$button.Text='START'
$button.SetBounds(110,65,180,70)
$status=New-Object Windows.Forms.Label
$status.SetBounds(20,155,365,80)
$status.Text='OpenVPN engine and driver required'
$form.Controls.AddRange(@($button,$status))
$script:proc=$null
$button.Add_Click({
 if($script:proc -and !$script:proc.HasExited){$script:proc.Kill();$script:proc=$null;$button.Text='START';$status.Text='Stopped';return}
 if(!(Test-Path $engine)){$status.Text='Engine missing; this is a prototype';return}
 $status.Text='Engine integration requires profile validation and driver setup.'
})
$form.Add_FormClosing({if($script:proc -and !$script:proc.HasExited){$script:proc.Kill()}})
[void]$form.ShowDialog()
