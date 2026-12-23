// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package statsbomb

import (
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
)

type named struct {
	ID   *contract.WholeNumber `json:"id"`
	Name string                `json:"name"`
}

type rawEvent struct {
	ID           string                `json:"id"`
	Index        contract.WholeNumber  `json:"index"`
	Period       contract.WholeNumber  `json:"period"`
	Timestamp    string                `json:"timestamp"`
	Minute       *contract.WholeNumber `json:"minute"`
	Second       *contract.WholeNumber `json:"second"`
	Type         named                 `json:"type"`
	Team         named                 `json:"team"`
	Player       *named                `json:"player"`
	Location     []float64             `json:"location"`
	Counterpress bool                  `json:"counterpress"`

	Pass           rawPass           `json:"pass"`
	BallReceipt    rawBallReceipt    `json:"ball_receipt"`
	Carry          rawCarry          `json:"carry"`
	Dribble        rawDribble        `json:"dribble"`
	Shot           rawShot           `json:"shot"`
	Goalkeeper     rawGoalkeeper     `json:"goalkeeper"`
	Block          rawBlock          `json:"block"`
	Interception   rawInterception   `json:"interception"`
	Clearance      rawClearance      `json:"clearance"`
	BallRecovery   rawBallRecovery   `json:"ball_recovery"`
	Duel           rawDuel           `json:"duel"`
	FiftyFifty     rawFiftyFifty     `json:"50_50"`
	Miscontrol     rawMiscontrol     `json:"miscontrol"`
	FoulCommitted  rawFoulCommitted  `json:"foul_committed"`
	FoulWon        rawFoulWon        `json:"foul_won"`
	BadBehaviour   rawBadBehaviour   `json:"bad_behaviour"`
	Substitution   rawSubstitution   `json:"substitution"`
	PlayerOff      rawPlayerOff      `json:"player_off"`
	Tactics        rawTactics        `json:"tactics"`
	HalfStart      rawHalfStart      `json:"half_start"`
	HalfEnd        rawHalfEnd        `json:"half_end"`
	InjuryStoppage rawInjuryStoppage `json:"injury_stoppage"`
}

type rawPass struct {
	Recipient        *named    `json:"recipient"`
	Length           *float64  `json:"length"`
	Angle            *float64  `json:"angle"`
	Height           *named    `json:"height"`
	EndLocation      []float64 `json:"end_location"`
	Type             *named    `json:"type"`
	BodyPart         *named    `json:"body_part"`
	Technique        *named    `json:"technique"`
	Outcome          *named    `json:"outcome"`
	Backheel         bool      `json:"backheel"`
	Deflected        bool      `json:"deflected"`
	Miscommunication bool      `json:"miscommunication"`
	Cross            bool      `json:"cross"`
	CutBack          bool      `json:"cut_back"`
	Switch           bool      `json:"switch"`
	ShotAssist       bool      `json:"shot_assist"`
	GoalAssist       bool      `json:"goal_assist"`
	AerialWon        bool      `json:"aerial_won"`
}

type rawBallReceipt struct {
	Outcome *named `json:"outcome"`
}

type rawCarry struct {
	EndLocation []float64 `json:"end_location"`
}

type rawDribble struct {
	Outcome *named `json:"outcome"`
	Nutmeg  bool   `json:"nutmeg"`
	Overrun bool   `json:"overrun"`
	NoTouch bool   `json:"no_touch"`
}

type rawShot struct {
	EndLocation    []float64       `json:"end_location"`
	Type           *named          `json:"type"`
	Outcome        *named          `json:"outcome"`
	Technique      *named          `json:"technique"`
	BodyPart       *named          `json:"body_part"`
	FirstTime      bool            `json:"first_time"`
	OneOnOne       bool            `json:"one_on_one"`
	OpenGoal       bool            `json:"open_goal"`
	AerialWon      bool            `json:"aerial_won"`
	Deflected      bool            `json:"deflected"`
	Redirect       bool            `json:"redirect"`
	FollowsDribble bool            `json:"follows_dribble"`
	FreezeFrame    []rawShotPlayer `json:"freeze_frame"`
}

type rawShotPlayer struct {
	Player   *named    `json:"player"`
	Position *named    `json:"position"`
	Teammate *bool     `json:"teammate"`
	Location []float64 `json:"location"`
}

type rawGoalkeeper struct {
	Type        *named    `json:"type"`
	Outcome     *named    `json:"outcome"`
	Position    *named    `json:"position"`
	Technique   *named    `json:"technique"`
	BodyPart    *named    `json:"body_part"`
	EndLocation []float64 `json:"end_location"`
}

type rawBlock struct {
	Deflection bool `json:"deflection"`
	Offensive  bool `json:"offensive"`
	SaveBlock  bool `json:"save_block"`
}

type rawInterception struct {
	Outcome *named `json:"outcome"`
}

type rawClearance struct {
	BodyPart  *named `json:"body_part"`
	AerialWon bool   `json:"aerial_won"`
}

type rawBallRecovery struct {
	Offensive       bool `json:"offensive"`
	RecoveryFailure bool `json:"recovery_failure"`
}

type rawDuel struct {
	Type    *named `json:"type"`
	Outcome *named `json:"outcome"`
}

type rawFiftyFifty struct {
	Outcome *named `json:"outcome"`
}

type rawMiscontrol struct {
	AerialWon bool `json:"aerial_won"`
}

type rawFoulCommitted struct {
	Type      *named `json:"type"`
	Card      *named `json:"card"`
	Advantage bool   `json:"advantage"`
	Penalty   bool   `json:"penalty"`
	Offensive bool   `json:"offensive"`
}

type rawFoulWon struct {
	Defensive bool `json:"defensive"`
	Advantage bool `json:"advantage"`
	Penalty   bool `json:"penalty"`
}

type rawBadBehaviour struct {
	Card *named `json:"card"`
}

type rawSubstitution struct {
	Replacement *named `json:"replacement"`
	Outcome     *named `json:"outcome"`
}

type rawPlayerOff struct {
	Permanent bool `json:"permanent"`
}

type rawTactics struct {
	Formation *contract.WholeNumber `json:"formation"`
	Lineup    []rawLineupPlayer     `json:"lineup"`
}

type rawLineupPlayer struct {
	Player       *named                `json:"player"`
	Position     *named                `json:"position"`
	JerseyNumber *contract.WholeNumber `json:"jersey_number"`
}

type rawHalfStart struct {
	LateVideoStart bool `json:"late_video_start"`
}

type rawHalfEnd struct {
	EarlyVideoEnd  bool `json:"early_video_end"`
	MatchSuspended bool `json:"match_suspended"`
}

type rawInjuryStoppage struct {
	InChain bool `json:"in_chain"`
}

type rawFrame struct {
	EventUUID   string           `json:"event_uuid"`
	VisibleArea []float64        `json:"visible_area"`
	FreezeFrame []rawFramePlayer `json:"freeze_frame"`
}

type rawFramePlayer struct {
	Teammate *bool     `json:"teammate"`
	Actor    *bool     `json:"actor"`
	Keeper   *bool     `json:"keeper"`
	Location []float64 `json:"location"`
}
