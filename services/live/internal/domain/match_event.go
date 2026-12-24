// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "math"

// MaxIndex is the largest index a MatchEvent may have, which the stores keep in 32
// bits.
const MaxIndex = math.MaxInt32

// MatchEvent is one thing that happened in a Match, as a Replay publishes it:
// contracts/live/match-event.schema.json. At most one of the details is there,
// the one of its Type.
type MatchEvent struct {
	Replay      ReplayID       `json:"replay"`
	Index       int            `json:"index"`
	TotalEvents int            `json:"totalEvents"`
	Period      int            `json:"period"`
	PeriodTime  PeriodTime     `json:"periodTimeMs"`
	Minute      int            `json:"minute"`
	Second      int            `json:"second"`
	Type        MatchEventType `json:"type"`
	Team        Side           `json:"team"`
	Player      *Player        `json:"player,omitzero"`
	Location    *Location      `json:"location,omitzero"`
	EndLocation *Location      `json:"endLocation,omitzero"`

	Pass           *Pass           `json:"pass,omitzero"`
	BallReceipt    *BallReceipt    `json:"ballReceipt,omitzero"`
	Dribble        *Dribble        `json:"dribble,omitzero"`
	DribbledPast   *DribbledPast   `json:"dribbledPast,omitzero"`
	Shot           *Shot           `json:"shot,omitzero"`
	Goalkeeper     *Goalkeeper     `json:"goalkeeper,omitzero"`
	Block          *Block          `json:"block,omitzero"`
	Interception   *Interception   `json:"interception,omitzero"`
	Clearance      *Clearance      `json:"clearance,omitzero"`
	BallRecovery   *BallRecovery   `json:"ballRecovery,omitzero"`
	Duel           *Duel           `json:"duel,omitzero"`
	FiftyFifty     *FiftyFifty     `json:"fiftyFifty,omitzero"`
	Pressure       *Pressure       `json:"pressure,omitzero"`
	Miscontrol     *Miscontrol     `json:"miscontrol,omitzero"`
	FoulCommitted  *FoulCommitted  `json:"foulCommitted,omitzero"`
	FoulWon        *FoulWon        `json:"foulWon,omitzero"`
	BadBehaviour   *BadBehaviour   `json:"badBehaviour,omitzero"`
	Substitution   *Substitution   `json:"substitution,omitzero"`
	PlayerOff      *PlayerOff      `json:"playerOff,omitzero"`
	Tactics        *Tactics        `json:"tactics,omitzero"`
	PeriodStart    *PeriodStart    `json:"periodStart,omitzero"`
	PeriodEnd      *PeriodEnd      `json:"periodEnd,omitzero"`
	InjuryStoppage *InjuryStoppage `json:"injuryStoppage,omitzero"`

	FreezeFrame *FreezeFrame `json:"freezeFrame,omitzero"`
}

// PeriodTime is how long after the start of its period a MatchEvent happened,
// in milliseconds.
type PeriodTime int64

// Player is a player by name, and by the id of the catalog when it knows them.
type Player struct {
	ID   PlayerID `json:"id,omitzero"`
	Name string   `json:"name"`
}

// Location is a point of the pitch, seen by the Team that acts: X goes from 0,
// its own goal line, to 120, and Y from 0, its left, to 80. Z, the height at the
// goal, is there only where a shot ends.
type Location struct {
	X float64  `json:"x"`
	Y float64  `json:"y"`
	Z *float64 `json:"z,omitzero"`
}

// Pass holds the details of a PASS: its length in yards and its angle in radians, 0 straight ahead and positive clockwise.
type Pass struct {
	Recipient        *Player       `json:"recipient,omitzero"`
	Length           float64       `json:"length"`
	Angle            float64       `json:"angle"`
	Height           PassHeight    `json:"height"`
	Type             PassType      `json:"type,omitzero"`
	BodyPart         BodyPart      `json:"bodyPart,omitzero"`
	Technique        PassTechnique `json:"technique,omitzero"`
	Outcome          PassOutcome   `json:"outcome,omitzero"`
	Backheel         bool          `json:"backheel,omitzero"`
	Deflected        bool          `json:"deflected,omitzero"`
	Miscommunication bool          `json:"miscommunication,omitzero"`
	Cross            bool          `json:"cross,omitzero"`
	CutBack          bool          `json:"cutBack,omitzero"`
	Switch           bool          `json:"switch,omitzero"`
	ShotAssist       bool          `json:"shotAssist,omitzero"`
	GoalAssist       bool          `json:"goalAssist,omitzero"`
	AerialWon        bool          `json:"aerialWon,omitzero"`
	Counterpress     bool          `json:"counterpress,omitzero"`
}

// BallReceipt holds the details of a BALL_RECEIPT that failed.
type BallReceipt struct {
	Outcome ReceiptOutcome `json:"outcome"`
}

// Dribble holds the details of a DRIBBLE.
type Dribble struct {
	Outcome DribbleOutcome `json:"outcome"`
	Nutmeg  bool           `json:"nutmeg,omitzero"`
	Overrun bool           `json:"overrun,omitzero"`
	NoTouch bool           `json:"noTouch,omitzero"`
}

// DribbledPast holds the details of a DRIBBLED_PAST.
type DribbledPast struct {
	Counterpress bool `json:"counterpress,omitzero"`
}

// Shot holds the details of a SHOT, with the players around it when known.
type Shot struct {
	Type           ShotType      `json:"type"`
	Outcome        ShotOutcome   `json:"outcome"`
	Technique      ShotTechnique `json:"technique"`
	BodyPart       BodyPart      `json:"bodyPart"`
	FirstTime      bool          `json:"firstTime,omitzero"`
	OneOnOne       bool          `json:"oneOnOne,omitzero"`
	OpenGoal       bool          `json:"openGoal,omitzero"`
	AerialWon      bool          `json:"aerialWon,omitzero"`
	Deflected      bool          `json:"deflected,omitzero"`
	Redirect       bool          `json:"redirect,omitzero"`
	FollowsDribble bool          `json:"followsDribble,omitzero"`
	Players        []ShotPlayer  `json:"players,omitzero"`
}

// ShotPlayer is a player around a SHOT, a teammate of who shoots or not.
type ShotPlayer struct {
	Player   Player         `json:"player"`
	Teammate bool           `json:"teammate"`
	Position PlayerPosition `json:"position"`
	Location Location       `json:"location"`
}

// Goalkeeper holds the details of a GOALKEEPER.
type Goalkeeper struct {
	Action    GoalkeeperAction    `json:"action"`
	Outcome   GoalkeeperOutcome   `json:"outcome,omitzero"`
	Stance    GoalkeeperStance    `json:"stance,omitzero"`
	Technique GoalkeeperTechnique `json:"technique,omitzero"`
	BodyPart  BodyPart            `json:"bodyPart,omitzero"`
}

// Block holds the details of a BLOCK.
type Block struct {
	Deflection   bool `json:"deflection,omitzero"`
	Offensive    bool `json:"offensive,omitzero"`
	SaveBlock    bool `json:"saveBlock,omitzero"`
	Counterpress bool `json:"counterpress,omitzero"`
}

// Interception holds the details of an INTERCEPTION.
type Interception struct {
	Outcome      ChallengeOutcome `json:"outcome"`
	Counterpress bool             `json:"counterpress,omitzero"`
}

// Clearance holds the details of a CLEARANCE.
type Clearance struct {
	BodyPart  BodyPart `json:"bodyPart,omitzero"`
	AerialWon bool     `json:"aerialWon,omitzero"`
}

// BallRecovery holds the details of a BALL_RECOVERY.
type BallRecovery struct {
	Offensive bool `json:"offensive,omitzero"`
	Failed    bool `json:"failed,omitzero"`
}

// Duel holds the details of a DUEL.
type Duel struct {
	Type         DuelType         `json:"type"`
	Outcome      ChallengeOutcome `json:"outcome,omitzero"`
	Counterpress bool             `json:"counterpress,omitzero"`
}

// FiftyFifty holds the details of a FIFTY_FIFTY.
type FiftyFifty struct {
	Outcome      FiftyFiftyOutcome `json:"outcome"`
	Counterpress bool              `json:"counterpress,omitzero"`
}

// Pressure holds the details of a PRESSURE.
type Pressure struct {
	Counterpress bool `json:"counterpress,omitzero"`
}

// Miscontrol holds the details of a MISCONTROL.
type Miscontrol struct {
	AerialWon bool `json:"aerialWon,omitzero"`
}

// FoulCommitted holds the details of a FOUL_COMMITTED.
type FoulCommitted struct {
	Type         FoulType `json:"type,omitzero"`
	Card         Card     `json:"card,omitzero"`
	Advantage    bool     `json:"advantage,omitzero"`
	Penalty      bool     `json:"penalty,omitzero"`
	Offensive    bool     `json:"offensive,omitzero"`
	Counterpress bool     `json:"counterpress,omitzero"`
}

// FoulWon holds the details of a FOUL_WON.
type FoulWon struct {
	Defensive bool `json:"defensive,omitzero"`
	Advantage bool `json:"advantage,omitzero"`
	Penalty   bool `json:"penalty,omitzero"`
}

// BadBehaviour holds the details of a BAD_BEHAVIOUR.
type BadBehaviour struct {
	Card Card `json:"card"`
}

// Substitution holds the details of a SUBSTITUTION, whose Player is the one replaced.
type Substitution struct {
	Replacement Player             `json:"replacement"`
	Reason      SubstitutionReason `json:"reason,omitzero"`
}

// PlayerOff holds the details of a PLAYER_OFF.
type PlayerOff struct {
	Permanent bool `json:"permanent,omitzero"`
}

// Tactics holds the details of a STARTING_XI or a TACTICAL_SHIFT: the formation, such as 442, and who plays where.
type Tactics struct {
	Formation int            `json:"formation"`
	Lineup    []LineupPlayer `json:"lineup"`
}

// LineupPlayer is a player of a Tactics.
type LineupPlayer struct {
	Player       Player         `json:"player"`
	JerseyNumber int            `json:"jerseyNumber"`
	Position     PlayerPosition `json:"position"`
}

// PeriodStart holds the details of a PERIOD_START.
type PeriodStart struct {
	LateVideoStart bool `json:"lateVideoStart,omitzero"`
}

// PeriodEnd holds the details of a PERIOD_END.
type PeriodEnd struct {
	EarlyVideoEnd  bool `json:"earlyVideoEnd,omitzero"`
	MatchSuspended bool `json:"matchSuspended,omitzero"`
}

// InjuryStoppage holds the details of an INJURY_STOPPAGE.
type InjuryStoppage struct {
	InChain bool `json:"inChain,omitzero"`
}

// FreezeFrame is what the camera saw at the instant of a MatchEvent: the corners
// of the visible area and the players in it.
type FreezeFrame struct {
	VisibleArea []Location     `json:"visibleArea"`
	Players     []FramedPlayer `json:"players"`
}

// FramedPlayer is a nameless player of a FreezeFrame: whether a teammate of who
// acts, who acts, and a goalkeeper.
type FramedPlayer struct {
	Teammate bool     `json:"teammate"`
	Actor    bool     `json:"actor"`
	Keeper   bool     `json:"keeper"`
	Location Location `json:"location"`
}
