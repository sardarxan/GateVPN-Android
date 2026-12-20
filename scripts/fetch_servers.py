import base64, csv, io, json, pathlib, urllib.request, datetime, ipaddress
URL = "https://www.vpngate.net/api/iphone/"
with urllib.request.urlopen(URL, timeout=45) as response:
    raw = response.read(20_000_001)
if len(raw)>20_000_000: raise ValueError("Response too large")
lines = raw.decode("utf-8-sig").splitlines()
header = next(i for i,l in enumerate(lines) if l.startswith("#HostName,"))
lines[header]=lines[header][1:]
servers=[]
seen=set()
for row in csv.DictReader(io.StringIO("\n".join(l for l in lines[header:] if l!="*"))):
    try:
        ip=str(ipaddress.ip_address(row["IP"]))
        if not ipaddress.ip_address(ip).is_global: continue
        config=base64.b64decode(row["OpenVPN_ConfigData_Base64"],validate=True).decode("utf-8")
        if len(config)>100000 or not any(l.strip().startswith("remote ") for l in config.splitlines()): continue
        if config in seen: continue
        seen.add(config)
        servers.append(dict(host=row["HostName"],ip=ip,country=row["CountryLong"],country_code=row["CountryShort"],score=int(row["Score"]),ping=int(row["Ping"]) if row["Ping"].isdigit() else None,speed=int(row["Speed"]),config_base64=row["OpenVPN_ConfigData_Base64"]))
    except (ValueError,KeyError,TypeError): continue
if not servers: raise RuntimeError("No valid profiles; preserving previous catalog")
servers.sort(key=lambda s:s["score"],reverse=True)
p=pathlib.Path("data/servers.json")
p.parent.mkdir(parents=True,exist_ok=True)
tmp=p.with_suffix(".tmp")
tmp.write_text(json.dumps({"version":1,"updated_at":datetime.datetime.now(datetime.timezone.utc).isoformat(),"servers":servers},ensure_ascii=False),encoding="utf-8")
tmp.replace(p)
print(f"Saved {len(servers)} profiles")
