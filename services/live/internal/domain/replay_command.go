// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

// ReplayCommand is what the viewer of a Replay asks of it: it returns the Replay
// as asked. Obeying it again changes nothing. Give it to Obey.
type ReplayCommand func(Replay) Replay

// PauseCommand asks for a pause that lasts until a ResumeCommand, whoever comes to
// watch.
func PauseCommand(r Replay) Replay {
	r = r.movedTo(ReplayPaused)
	r.PauseRequested = r.State == ReplayPaused

	return r
}

// ResumeCommand undoes a PauseCommand: the Replay goes on as soon as it is
// Attended.
func ResumeCommand(r Replay) Replay {
	r.PauseRequested = false

	return r
}

// EndCommand asks the Replay to stop for good.
func EndCommand(r Replay) Replay {
	return r.Ended()
}

// SpeedCommand asks the Replay to play at speed from where it is.
func SpeedCommand(speed Speed) ReplayCommand {
	return func(r Replay) Replay {
		r.Speed = speed

		return r
	}
}

// Obey returns r after command, or a DomainError of ReplayNotActiveCode if r is
// not active.
func (r Replay) Obey(command ReplayCommand) (Replay, error) {
	if !r.State.Active() {
		return Replay{}, NewDomainError(ReplayNotActiveCode, "The Replay is "+string(r.State)+" and takes no more commands.")
	}

	return command(r), nil
}
