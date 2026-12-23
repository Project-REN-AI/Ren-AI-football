// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package statsbomb

import "github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"

type eventType struct {
	translated    domain.MatchEventType
	needsPlayer   bool
	needsLocation bool
	details       func(r *reader, raw *rawEvent, event *domain.MatchEvent)
}

// eventTypes has every event type of the Open Data, by its lowercase name.
// https://github.com/statsbomb/open-data/blob/master/doc/Open%20Data%20Events%20v4.0.0.pdf
var eventTypes = map[string]eventType{
	"pass":              {domain.EventPass, true, true, passDetails},
	"ball receipt*":     {domain.EventBallReceipt, true, true, ballReceiptDetails},
	"carry":             {domain.EventCarry, true, true, carryDetails},
	"dribble":           {domain.EventDribble, true, true, dribbleDetails},
	"dribbled past":     {domain.EventDribbledPast, true, true, dribbledPastDetails},
	"shot":              {domain.EventShot, true, true, shotDetails},
	"goal keeper":       {domain.EventGoalkeeper, true, false, goalkeeperDetails},
	"block":             {domain.EventBlock, true, true, blockDetails},
	"interception":      {domain.EventInterception, true, true, interceptionDetails},
	"clearance":         {domain.EventClearance, true, true, clearanceDetails},
	"ball recovery":     {domain.EventBallRecovery, true, true, ballRecoveryDetails},
	"duel":              {domain.EventDuel, true, true, duelDetails},
	"50/50":             {domain.EventFiftyFifty, true, true, fiftyFiftyDetails},
	"pressure":          {domain.EventPressure, true, true, pressureDetails},
	"shield":            {domain.EventShield, true, true, noDetails},
	"miscontrol":        {domain.EventMiscontrol, true, true, miscontrolDetails},
	"dispossessed":      {domain.EventDispossessed, true, true, noDetails},
	"error":             {domain.EventError, true, true, noDetails},
	"foul committed":    {domain.EventFoulCommitted, true, true, foulCommittedDetails},
	"foul won":          {domain.EventFoulWon, true, true, foulWonDetails},
	"offside":           {domain.EventOffside, true, true, noDetails},
	"bad behaviour":     {domain.EventBadBehaviour, true, false, badBehaviourDetails},
	"own goal against":  {domain.EventOwnGoalAgainst, true, true, noDetails},
	"own goal for":      {domain.EventOwnGoalFor, false, false, noDetails},
	"substitution":      {domain.EventSubstitution, true, false, substitutionDetails},
	"player off":        {domain.EventPlayerOff, true, false, playerOffDetails},
	"player on":         {domain.EventPlayerOn, true, false, noDetails},
	"starting xi":       {domain.EventStartingXi, false, false, tacticsDetails},
	"tactical shift":    {domain.EventTacticalShift, false, false, tacticsDetails},
	"half start":        {domain.EventPeriodStart, false, false, periodStartDetails},
	"half end":          {domain.EventPeriodEnd, false, false, periodEndDetails},
	"injury stoppage":   {domain.EventInjuryStoppage, false, false, injuryStoppageDetails},
	"referee ball-drop": {domain.EventRefereeBallDrop, false, false, noDetails},
	"camera on":         {domain.EventCameraOn, false, false, noDetails},
	"camera off":        {domain.EventCameraOff, false, false, noDetails},
}

func noDetails(*reader, *rawEvent, *domain.MatchEvent) {}

func unlessEmpty[T comparable](details T) *T {
	if details == *new(T) {
		return nil
	}

	return &details
}

func passDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	pass := raw.Pass
	event.EndLocation = new(r.location("pass end_location", pass.EndLocation))
	event.Pass = &domain.Pass{
		Recipient:        r.optionalPlayer("pass recipient", pass.Recipient),
		Length:           present(r, "pass length", pass.Length),
		Angle:            present(r, "pass angle", pass.Angle),
		Height:           required(r, "pass height", pass.Height, passHeights),
		Type:             optional(r, "pass type", pass.Type, passTypes),
		BodyPart:         optional(r, "pass body_part", pass.BodyPart, bodyParts),
		Technique:        optional(r, "pass technique", pass.Technique, passTechniques),
		Outcome:          optional(r, "pass outcome", pass.Outcome, passOutcomes),
		Backheel:         pass.Backheel,
		Deflected:        pass.Deflected,
		Miscommunication: pass.Miscommunication,
		Cross:            pass.Cross,
		CutBack:          pass.CutBack,
		Switch:           pass.Switch,
		ShotAssist:       pass.ShotAssist,
		GoalAssist:       pass.GoalAssist,
		AerialWon:        pass.AerialWon,
		Counterpress:     raw.Counterpress,
	}
}

func ballReceiptDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.BallReceipt = unlessEmpty(domain.BallReceipt{
		Outcome: optional(r, "ball_receipt outcome", raw.BallReceipt.Outcome, receiptOutcomes),
	})
}

func carryDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.EndLocation = new(r.location("carry end_location", raw.Carry.EndLocation))
}

func dribbleDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.Dribble = &domain.Dribble{
		Outcome: required(r, "dribble outcome", raw.Dribble.Outcome, dribbleOutcomes),
		Nutmeg:  raw.Dribble.Nutmeg,
		Overrun: raw.Dribble.Overrun,
		NoTouch: raw.Dribble.NoTouch,
	}
}

func dribbledPastDetails(_ *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.DribbledPast = unlessEmpty(domain.DribbledPast{Counterpress: raw.Counterpress})
}

func shotDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	shot := raw.Shot

	var players []domain.ShotPlayer
	for _, player := range shot.FreezeFrame {
		players = append(players, domain.ShotPlayer{
			Player:   r.player("shot freeze_frame player", player.Player),
			Teammate: present(r, "shot freeze_frame teammate", player.Teammate),
			Position: required(r, "shot freeze_frame position", player.Position, playerPositions),
			Location: r.location("shot freeze_frame location", player.Location),
		})
	}

	event.EndLocation = r.shotEnd(shot.EndLocation)
	event.Shot = &domain.Shot{
		Type:           required(r, "shot type", shot.Type, shotTypes),
		Outcome:        required(r, "shot outcome", shot.Outcome, shotOutcomes),
		Technique:      required(r, "shot technique", shot.Technique, shotTechniques),
		BodyPart:       required(r, "shot body_part", shot.BodyPart, bodyParts),
		FirstTime:      shot.FirstTime,
		OneOnOne:       shot.OneOnOne,
		OpenGoal:       shot.OpenGoal,
		AerialWon:      shot.AerialWon,
		Deflected:      shot.Deflected,
		Redirect:       shot.Redirect,
		FollowsDribble: shot.FollowsDribble,
		Players:        players,
	}
}

func goalkeeperDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	goalkeeper := raw.Goalkeeper
	event.EndLocation = r.optionalLocation("goalkeeper end_location", goalkeeper.EndLocation)
	event.Goalkeeper = &domain.Goalkeeper{
		Action:    required(r, "goalkeeper type", goalkeeper.Type, goalkeeperActions),
		Outcome:   optional(r, "goalkeeper outcome", goalkeeper.Outcome, goalkeeperOutcomes),
		Stance:    optional(r, "goalkeeper position", goalkeeper.Position, goalkeeperStances),
		Technique: optional(r, "goalkeeper technique", goalkeeper.Technique, goalkeeperTechniques),
		BodyPart:  optional(r, "goalkeeper body_part", goalkeeper.BodyPart, bodyParts),
	}
}

func blockDetails(_ *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.Block = unlessEmpty(domain.Block{
		Deflection:   raw.Block.Deflection,
		Offensive:    raw.Block.Offensive,
		SaveBlock:    raw.Block.SaveBlock,
		Counterpress: raw.Counterpress,
	})
}

func interceptionDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.Interception = &domain.Interception{
		Outcome:      required(r, "interception outcome", raw.Interception.Outcome, challengeOutcomes),
		Counterpress: raw.Counterpress,
	}
}

func clearanceDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.Clearance = unlessEmpty(domain.Clearance{
		BodyPart:  optional(r, "clearance body_part", raw.Clearance.BodyPart, bodyParts),
		AerialWon: raw.Clearance.AerialWon,
	})
}

func ballRecoveryDetails(_ *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.BallRecovery = unlessEmpty(domain.BallRecovery{
		Offensive: raw.BallRecovery.Offensive,
		Failed:    raw.BallRecovery.RecoveryFailure,
	})
}

func duelDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.Duel = &domain.Duel{
		Type:         required(r, "duel type", raw.Duel.Type, duelTypes),
		Outcome:      optional(r, "duel outcome", raw.Duel.Outcome, challengeOutcomes),
		Counterpress: raw.Counterpress,
	}
}

func fiftyFiftyDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.FiftyFifty = &domain.FiftyFifty{
		Outcome:      required(r, "50_50 outcome", raw.FiftyFifty.Outcome, fiftyFiftyOutcomes),
		Counterpress: raw.Counterpress,
	}
}

func pressureDetails(_ *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.Pressure = unlessEmpty(domain.Pressure{Counterpress: raw.Counterpress})
}

func miscontrolDetails(_ *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.Miscontrol = unlessEmpty(domain.Miscontrol{AerialWon: raw.Miscontrol.AerialWon})
}

func foulCommittedDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.FoulCommitted = unlessEmpty(domain.FoulCommitted{
		Type:         optional(r, "foul_committed type", raw.FoulCommitted.Type, foulTypes),
		Card:         optional(r, "foul_committed card", raw.FoulCommitted.Card, cards),
		Advantage:    raw.FoulCommitted.Advantage,
		Penalty:      raw.FoulCommitted.Penalty,
		Offensive:    raw.FoulCommitted.Offensive,
		Counterpress: raw.Counterpress,
	})
}

func foulWonDetails(_ *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.FoulWon = unlessEmpty(domain.FoulWon(raw.FoulWon))
}

func badBehaviourDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.BadBehaviour = &domain.BadBehaviour{
		Card: required(r, "bad_behaviour card", raw.BadBehaviour.Card, cards),
	}
}

func substitutionDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.Substitution = &domain.Substitution{
		Replacement: r.player("substitution replacement", raw.Substitution.Replacement),
		Reason:      optional(r, "substitution outcome", raw.Substitution.Outcome, substitutionReasons),
	}
}

func playerOffDetails(_ *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.PlayerOff = unlessEmpty(domain.PlayerOff(raw.PlayerOff))
}

func tacticsDetails(r *reader, raw *rawEvent, event *domain.MatchEvent) {
	if len(raw.Tactics.Lineup) == 0 {
		r.refuse("has no tactics lineup")
	}

	lineup := make([]domain.LineupPlayer, 0, len(raw.Tactics.Lineup))
	for _, player := range raw.Tactics.Lineup {
		lineup = append(lineup, domain.LineupPlayer{
			Player:       r.player("tactics lineup player", player.Player),
			JerseyNumber: r.count("tactics lineup jersey_number", player.JerseyNumber, 0),
			Position:     required(r, "tactics lineup position", player.Position, playerPositions),
		})
	}

	event.Tactics = &domain.Tactics{
		Formation: r.count("tactics formation", raw.Tactics.Formation, 1),
		Lineup:    lineup,
	}
}

func periodStartDetails(_ *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.PeriodStart = unlessEmpty(domain.PeriodStart(raw.HalfStart))
}

func periodEndDetails(_ *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.PeriodEnd = unlessEmpty(domain.PeriodEnd(raw.HalfEnd))
}

func injuryStoppageDetails(_ *reader, raw *rawEvent, event *domain.MatchEvent) {
	event.InjuryStoppage = unlessEmpty(domain.InjuryStoppage(raw.InjuryStoppage))
}
