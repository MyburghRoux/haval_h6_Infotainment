import { useState } from 'react'
import { motion } from 'framer-motion'
import { useCar } from '../car'

const GEARS = ['P', 'R', 'N', 'D']
const GEAR_COUNTS = [1, 2, 3, 4, 5, 6, 7, 8]

export default function Controls() {
  const { s, act } = useCar()
  const [tuning, setTuning] = useState(false)
  const canArm = s.launchControl && s.gear === 'D' && s.speed <= 2 && !s.launchActive

  return (
    <motion.div
      className="controls"
      initial={{ y: 80, opacity: 0 }}
      animate={{ y: 0, opacity: 1 }}
      exit={{ y: 80, opacity: 0 }}
      transition={{ type: 'spring', stiffness: 300, damping: 26 }}
    >
      <div className="ctrl-label">SIM</div>

      <button className={`ctrl-btn ignition ${s.ignition ? 'on' : ''}`} onClick={act.toggleIgnition}>
        {s.ignition ? 'ENGINE ON' : 'IGNITION'}
      </button>

      <div className="ctrl-gears">
        {GEARS.map((g) => (
          <button key={g} className={`ctrl-btn gear ${s.gear === g ? 'on' : ''}`} onClick={() => act.setGear(g)}>
            {g}
          </button>
        ))}
      </div>

      <span className={`gear-chip ${s.gear === 'D' ? 'on' : ''}`} title="Current gear">
        {s.gear === 'D' ? `G ${s.currentGear}/${s.gearCount}` : s.gear}
      </span>

      <div className="ctrl-throttle">
        <span>THROTTLE {Math.round(s.throttle)}%</span>
        <input
          type="range" min="0" max="100" value={s.throttle}
          onChange={(e) => act.setThrottle(Number(e.target.value))}
          className="throttle-slider"
        />
      </div>

      <button
        className={`ctrl-btn brake ${s.brake ? 'on' : ''}`}
        onPointerDown={() => act.setBrake(true)}
        onPointerUp={() => act.setBrake(false)}
        onPointerLeave={() => act.setBrake(false)}
      >
        BRAKE
      </button>

      <div className="ctrl-launch">
        <button
          className={`ctrl-btn launch-toggle ${s.launchControl ? 'on' : ''}`}
          onClick={act.toggleLaunchControl}
          aria-pressed={s.launchControl}
        >
          {s.launchControl ? '2-STEP ON' : '2-STEP'}
        </button>

        {s.launchControl && (
          <>
            <label className="launch-rpm">
              <span>RPM <b>{s.launchRpm}</b></span>
              <input
                type="range" min="1500" max="6000" step="100"
                value={s.launchRpm}
                onChange={(e) => act.setLaunchRpm(Number(e.target.value))}
                className="launch-rpm-slider"
              />
            </label>
            <button
              className={`ctrl-btn arm ${s.launchArmed ? 'on' : ''}`}
              disabled={!canArm}
              onClick={act.armLaunch}
            >
              {s.launchArmed ? 'ARMED' : 'ARM'}
            </button>
            <button
              className={`ctrl-btn launch-go ${s.launchActive ? 'active' : ''}`}
              disabled={!s.launchArmed}
              onClick={act.launch}
            >
              {s.launchActive ? 'LAUNCHING' : 'LAUNCH'}
            </button>
          </>
        )}
      </div>

      <button
        className={`ctrl-btn tune ${tuning ? 'on' : ''}`}
        onClick={() => setTuning((value) => !value)}
        aria-expanded={tuning}
      >
        GEARS
      </button>

      <span className={`awd-chip ${s.awdEngaged ? 'on' : ''}`}>
        {s.awdEngaged ? 'AWD' : '2WD'}
      </span>

      {tuning && (
        <div className="perf-panel">
          <div className="perf-head">
            <span>Gearbox</span>
            <button className="perf-close" type="button" onClick={() => setTuning(false)} aria-label="Close gearbox panel">×</button>
          </div>

          <label className="perf-row">
            <span>Forward gears</span>
            <select value={s.gearCount} onChange={(e) => act.setGearCount(Number(e.target.value))}>
              {GEAR_COUNTS.map((count) => <option key={count} value={count}>{count}</option>)}
            </select>
          </label>

          <p className="perf-note">The selected gear count changes the automatic shift points. 2-step launch controls are in the SIM bar.</p>
        </div>
      )}
    </motion.div>
  )
}
