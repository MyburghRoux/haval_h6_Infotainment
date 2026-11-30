// From network.txt + someip_config.xml (recon)
const IFACES = [
  ['eth0', '192.168.10.10', 'internal cluster', 'virtio'],
  ['eth1', '192.168.60.60', 'automotive backbone', 'ravb'],
  ['eth1_2', '172.16.2.99', 'ECU VLAN · body', 'vlan'],
  ['eth1_3', '172.16.3.99', 'ECU VLAN', 'vlan'],
  ['eth1_4', '172.16.4.99', 'ECU VLAN', 'vlan'],
  ['eth1_11', '172.16.11.99', 'ECU VLAN', 'vlan'],
  ['eth1_12', '172.16.12.99', 'ECU VLAN', 'vlan'],
  ['eth1_13', '172.16.13.99', 'ECU VLAN', 'vlan'],
  ['wlan0', '172.20.10.4', 'WiFi client (STA)', 'bcm'],
  ['wlan1', '192.168.40.193', 'car hotspot (AP)', 'bcm'],
]

const SERVICES = [
  ['0x0301', '32001', 'body / diagnostics master', 2],
  ['0x0201', '32011', 'ECU service', 1],
  ['0x0202', '32012', 'ECU service', 1],
  ['0x0204', '32002', 'ECU service', 1],
  ['0x0205', '32003', 'ECU service', 2],
  ['0x0203', '32004', 'ECU service', 2],
  ['0x0401', '32005', 'ECU service', 2],
  ['0x0402', '32006', 'request/response', 0],
  ['0x0403', '32007', 'request/response', 0],
]

export default function NetworkScreen() {
  return (
    <div className="net">
      <div className="net-col">
        <div className="net-card">
          <div className="snd-h">Multi-homed gateway <span className="clim-api">10 interfaces</span></div>
          <div className="net-ifaces">
            {IFACES.map(([name, ip, role, drv]) => (
              <div className={`nif nif-${drv}`} key={name}>
                <span className="nif-name">{name}</span>
                <span className="nif-ip">{ip}</span>
                <span className="nif-role">{role}</span>
              </div>
            ))}
          </div>
        </div>
      </div>

      <div className="net-col">
        <div className="net-card">
          <div className="snd-h">SOME/IP services <span className="clim-api">SD 239.192.255.251:30490</span></div>
          <div className="svc-table">
            <div className="svc-row svc-head"><span>ID</span><span>UDP</span><span>domain</span><span>evt</span></div>
            {SERVICES.map(([id, port, dom, ev]) => (
              <div className="svc-row" key={id}>
                <span className="svc-id">{id}</span>
                <span className="svc-port">{port}</span>
                <span className="svc-dom">{dom}</span>
                <span className="svc-ev">{ev ? `${ev}×` : '—'}</span>
              </div>
            ))}
          </div>
          <div className="net-foot">
            <div className="net-stat"><b>9</b><span>services</span></div>
            <div className="net-stat"><b>~10</b><span>ECUs answering</span></div>
            <div className="net-stat"><b>4</b><span>someipd daemons</span></div>
            <div className="net-stat ok"><b>LIVE</b><span>bus passive-loggable</span></div>
          </div>
        </div>
      </div>
    </div>
  )
}
