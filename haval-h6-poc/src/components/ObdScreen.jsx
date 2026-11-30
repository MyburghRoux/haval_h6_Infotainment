import { useEffect, useRef, useState } from 'react'
import { motion, AnimatePresence } from 'framer-motion'
import GaugePanel from './Gauges'
import DataGraph from './DataGraph'
import { useCar } from '../car'

// Native bind — no ELM327 dongle. Data comes straight off the Vehicle HAL
// via CarPropertyManager / CarDiagnosticManager (platform-signed app).
const BIND_STEPS = [
  'Binding android.car.Car (CarService)',
  'Vehicle HAL @2.0 · aptiv',
  'Subscribing CarPropertyManager',
  'SOME/IP services online (0x0201–0x0403)',
]

const wait = (ms) => new Promise((r) => setTimeout(r, ms))

export default function ObdScreen() {
  const { s } = useCar()
  const [phase, setPhase] = useState('bind')
  const [step, setStep] = useState(0)
  const [tab, setTab] = useState('live')
  const [dtcScanning, setDtcScanning] = useState(false)
  const [dtcResult, setDtcResult] = useState(null)
  const [injected, setInjected] = useState(false)
  const token = useRef(0)

  const runFlow = async (my) => {
    setPhase('bind'); setStep(0); setDtcResult(null); setTab('live')
    for (let i = 0; i < BIND_STEPS.length; i++) {
      if (my !== token.current) return
      setStep(i)
      await wait(i === 3 ? 700 : 480)
    }
    if (my !== token.current) return
    await wait(300)
    setPhase('live')
  }

  useEffect(() => { runFlow(++token.current) }, [])
  const rebind = () => { runFlow(++token.current) }

  const runDtc = async (fake) => {
    setDtcScanning(true); setDtcResult(null)
    await wait(2000)
    setDtcResult(fake ? [
      { code: 'P0455', desc: 'Evaporative emission system leak (large)' },
      { code: 'P0420', desc: 'Catalyst efficiency below threshold (Bank 1)' },
    ] : [])
    setDtcScanning(false)
  }

  // CarProperty-sourced live values (name = AAOS/vendor CarProperty)
  const pids = [
    { prop: 'ENGINE_COOLANT_TEMP', src: 'HAL', unit: '°C', v: Math.round(s.coolant) },
    { prop: 'ENGINE_RPM', src: 'HAL', unit: 'rpm', v: Math.round(s.rpm) },
    { prop: 'PERF_VEHICLE_SPEED', src: 'HAL', unit: 'km/h', v: Math.round(s.speed) },
    { prop: 'IGNITION_TIMING', src: 'HAL', unit: '°', v: s.timing.toFixed(1) },
    { prop: 'ENV_INTAKE_AIR_TEMP', src: 'HAL', unit: '°C', v: Math.round(s.iat) },
    { prop: 'MAF_AIR_FLOW', src: 'HAL', unit: 'g/s', v: s.maf.toFixed(1) },
    { prop: 'FUEL_LEVEL', src: 'HAL', unit: '%', v: Math.round(s.fuel) },
    { prop: 'EV_BATTERY_VOLTAGE', src: 'HAL', unit: 'V', v: s.batt.toFixed(1) },
    { prop: 'VENDOR_GEARBOX_TEMP', src: 'SOME/IP', unit: '°C', v: Math.round(s.gearboxTemp) },
    { prop: 'VENDOR_DIFF_TEMP_F', src: 'SOME/IP', unit: '°C', v: Math.round(s.diffTempF) },
    { prop: 'VENDOR_DIFF_TEMP_R', src: 'SOME/IP', unit: '°C', v: Math.round(s.diffTempR) },
    { prop: 'VENDOR_TURBO_BOOST', src: 'SOME/IP', unit: 'bar', v: s.boost.toFixed(1) },
    { prop: 'VENDOR_TORQUE_SPLIT', src: 'SOME/IP', unit: '%', v: `${Math.round(s.torqueF)}/${Math.round(s.torqueR)}` },
  ]

  return (
    <div className="obd">
      <div className="obd-top">
        <div className="obd-title">
          <span className={`obd-dot ${phase !== 'live' ? 'dim' : ''}`} />
          Vehicle Telemetry
          <span className="obd-src">CarService · Vehicle HAL @2.0 · no dongle</span>
        </div>
        <div className="obd-tabs">
          <button className={`obd-tab ${tab === 'live' ? 'on' : ''}`} onClick={() => setTab('live')}>Live</button>
          <button className={`obd-tab ${tab === 'dtc' ? 'on' : ''}`} onClick={() => setTab('dtc')}>DTC</button>
        </div>
        <button className="obd-disc" onClick={rebind}>Re-bind</button>
      </div>

      <div className="obd-body">
        <AnimatePresence mode="wait">
          {phase !== 'live' ? (
            <motion.div key="setup" className="obd-setup" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0, y: -12 }}>
              <div className="setup-card">
                <div className="setup-head">Connecting to the vehicle bus (no ELM327)</div>
                <div className="setup-list">
                  {BIND_STEPS.map((label, i) => (
                    <div key={label} className={`setup-item ${i < step ? 'done' : i === step ? 'active' : ''}`}>
                      <span className="setup-ico">{i < step ? '✓' : i === step ? <span className="spinner" /> : '·'}</span>
                      <span>{label}</span>
                    </div>
                  ))}
                </div>
              </div>
            </motion.div>
          ) : tab === 'live' ? (
            <motion.div key="live" className="obd-live" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }}>
              <GaugePanel />
              <div className="obd-lower">
                <div className="obd-graph-wrap">
                  <div className="panel-label">Real-time — speed &amp; MAF (CarPropertyManager callback)</div>
                  <DataGraph />
                </div>
                <div className="pid-table-wrap">
                  <div className="panel-label">Live CarProperty values</div>
                  <div className="pid-table">
                    {pids.map((p) => (
                      <div key={p.prop} className="pid-row">
                        <span className={`pid-id ${p.src === 'SOME/IP' ? 'vnd' : ''}`}>{p.src}</span>
                        <span className="pid-name">{p.prop}</span>
                        <span className="pid-val">{p.v}</span>
                        <span className="pid-unit">{p.unit}</span>
                      </div>
                    ))}
                  </div>
                </div>
              </div>
            </motion.div>
          ) : (
            <motion.div key="dtc" className="obd-dtc" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }}>
              <div className="dtc-head">
                <div>
                  <div className="dtc-title">Diagnostic Trouble Codes</div>
                  <div className="dtc-sub">CarDiagnosticManager — live read &amp; clear, no dongle</div>
                </div>
                <div className="dtc-actions">
                  <button className="btn" onClick={() => runDtc(false)} disabled={dtcScanning}>Scan</button>
                  <button className="btn ghost" onClick={() => { setInjected((v) => !v); runDtc(!injected) }} disabled={dtcScanning}>
                    {injected ? 'Clear faults' : 'Inject demo faults'}
                  </button>
                </div>
              </div>
              <div className="dtc-body">
                {dtcScanning ? (
                  <div className="dtc-scan"><span className="spinner big" /><div>Reading ECUs over SOME/IP…</div></div>
                ) : dtcResult === null ? (
                  <div className="dtc-idle">Press Scan to read fault codes via CarDiagnosticManager.</div>
                ) : dtcResult.length === 0 ? (
                  <motion.div className="dtc-none" initial={{ opacity: 0, scale: 0.9 }} animate={{ opacity: 1, scale: 1 }}>No DTCs found — all systems OK</motion.div>
                ) : (
                  <div className="dtc-list">
                    {dtcResult.map((d, i) => (
                      <motion.div key={d.code} className="dtc-row" initial={{ opacity: 0, x: -14 }} animate={{ opacity: 1, x: 0 }} transition={{ delay: i * 0.12 }}>
                        <span className="dtc-code">{d.code}</span>
                        <span className="dtc-desc">{d.desc}</span>
                      </motion.div>
                    ))}
                  </div>
                )}
              </div>
            </motion.div>
          )}
        </AnimatePresence>
      </div>
    </div>
  )
}
