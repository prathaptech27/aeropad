# AeroPad steering: diagnosis and tuning

This note documents the first steering correction on branch `fix/gyro-steering-trim-drift`.

## 1. Android correction included in this branch

`CarGyroEngine.kt` previously allowed adaptive trim to learn a stable phone tilt anywhere inside approximately +/-12 degrees. That can cancel a deliberate, small steering angle during a long corner.

The tracker is now constrained to 65% of the configured steering dead-zone (bounded to 0.5–3 degrees), requires low angular velocity, and moves at a slower maximum rate. It freezes as soon as the measured angle leaves that neutral region.

This is deliberately conservative: adaptive trim should remove tiny resting-position drift, not redefine a corner as centre.

## 2. Important distinction: analog wheel vs keyboard steering

The Android app sends a continuous signed 16-bit steering value in `gyro_roll` at the existing 125 Hz packet rate.

The PC receiver has two different output paths:

- **Keyboard mode:** converts the requested value into A/D key presses. This is necessarily approximate. A game sees only left/right key states, not a continuously variable steering axis.
- **Analog mode:** calls `InputBackend::set_steer_axis`. The Linux backend creates an ABS_X virtual input device when `AEROPAD_ANALOG_WHEEL=1` is set.

The Windows backend currently does not override `set_steer_axis`; the trait default is a no-op. Therefore, enabling `AEROPAD_ANALOG_WHEEL=1` on Windows will not create a working analog wheel. Windows needs a virtual gamepad/joystick backend (for example, a supported vJoy-based integration) before analog steering can work there.

For Linux, try the analog device only after confirming the game detects the AeroPad virtual steering device as a controller. Set the environment variable in the receiver launch environment:

```bash
AEROPAD_ANALOG_WHEEL=1 ./aeropad-receiver
```

If the game does not detect the virtual device, check the OS input-device list and game controller settings first. Do not tune gyro sensitivity to compensate for a missing axis device.

## 3. Suggested starting values

Use these as starting points, not universal values:

| Setting | Starting point | What it changes |
|---|---:|---|
| Dead-zone | 1.5–2.5 degrees | Rejects hand tremor around centre |
| Max lock | 35–45 degrees | Phone tilt needed for full steering |
| Curve exponent | 1.15–1.35 | Lower values give stronger response near centre |
| Prediction / lead | 0–10 ms | Adds response but can amplify noisy motion |
| Invert axis | Only if required | Corrects left/right direction |

Start with prediction at 0 ms. Increase it only if steering feels delayed after sensor and network latency have been checked.

## 4. Calibration and gameplay test

1. Put the phone in the exact landscape orientation and grip used while playing.
2. Open Car Gyro Studio and keep the phone still.
3. Press centre/calibrate while holding the phone in the comfortable neutral position.
4. Verify that the live angle stays close to 0 degrees and output stays close to 0%.
5. Tilt left by a small, comfortable amount and hold it for 5–10 seconds. Output must remain left; it must not slowly return to zero because of adaptive trim.
6. Repeat to the right.
7. Release the phone back to the calibrated neutral position. Output should return smoothly to zero without oscillating.
8. Test direction and sensitivity at low speed before testing at high speed.

Record the live angle, output percentage, and PC ping for each test. Change one setting at a time.

## 5. What still needs to be implemented for best-in-class steering

- Add a real analog virtual gamepad/joystick backend on Windows and map `set_steer_axis` to its X axis.
- Keep keyboard mode as a compatibility fallback for games that do not accept a controller axis.
- Add an in-app steering calibration wizard that asks the player to hold neutral, then tilt left and right; use it to detect axis direction and a comfortable full-lock angle.
- Add a telemetry view for sensor rate, UDP ping, packet age, raw angle, filtered angle, and final axis value.
- Test on each target game. Games apply different steering curves, speed sensitivity, steering assists, and keyboard repeat behaviour; there is no single phone angle that maps perfectly to every game.

## 6. Safety / failure behaviour

On disconnect or stale input, the PC receiver should release both keyboard steering keys and set the analog axis to zero. Keep the existing watchdog behaviour when changing the receiver.
