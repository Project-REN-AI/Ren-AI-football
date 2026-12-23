// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package statsbomb_test

import (
	"encoding/json/v2"
	"reflect"
	"slices"
	"strings"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/statsbomb"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	commonFields = `"period": 1, "timestamp": "00:12:31.250", "minute": 12, "second": 31, "team": {"id": 910000001, "name": "Aurora FC"}`

	person = `"player": {"id": 920000010, "name": "Jana Jardim"}`
	place  = `"location": [60.1, 40]`

	translatedPerson = `"player": {"id": "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d", "name": "Jana Jardim"}`
	translatedPlace  = `"location": {"x": 60.1, "y": 40}`
	translatedCommon = `"replay": "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9", "index": 1, "totalEvents": 1, "period": 1,
		"periodTimeMs": 751250, "minute": 12, "second": 31, "team": "HOME"`
)

var testReferences = domain.MatchReferences{
	HomeTeam: "910000001",
	AwayTeam: "910000002",
	Players:  map[string]domain.PlayerID{"920000010": knownPlayer},
}

type typeCase struct {
	raw      string
	want     string
	required []string
}

var typeCases = map[string]typeCase{
	"Pass": {
		raw: person + "," + place + `, "counterpress": true, "pass": {"recipient": {"id": 7, "name": "Bia Braga"}, "length": 0, "angle": -1.5,
			"height": {"id": 3, "name": "High Pass"}, "end_location": [70, 41.5], "type": {"id": 67, "name": "Throw-in"},
			"body_part": {"id": 69, "name": "Keeper Arm"}, "technique": {"id": 108, "name": "Through Ball"}, "outcome": {"id": 76, "name": "Pass Offside"},
			"backheel": true, "deflected": true, "miscommunication": true, "cross": true, "cut_back": true, "switch": true, "shot_assist": true,
			"goal_assist": true, "aerial_won": true}`,
		want: `"type": "PASS",` + translatedPerson + "," + translatedPlace + `, "endLocation": {"x": 70, "y": 41.5}, "pass": {
			"recipient": {"name": "Bia Braga"}, "length": 0, "angle": -1.5, "height": "HIGH", "type": "THROW_IN", "bodyPart": "KEEPER_ARM",
			"technique": "THROUGH_BALL", "outcome": "OFFSIDE", "backheel": true, "deflected": true, "miscommunication": true, "cross": true,
			"cutBack": true, "switch": true, "shotAssist": true, "goalAssist": true, "aerialWon": true, "counterpress": true}`,
		required: []string{"player", "location", "pass", "pass.length", "pass.angle", "pass.height", "pass.end_location"},
	},
	"Ball Receipt*": {
		raw:      person + "," + place + `, "ball_receipt": {"outcome": {"id": 9, "name": "Incomplete"}}`,
		want:     `"type": "BALL_RECEIPT",` + translatedPerson + "," + translatedPlace + `, "ballReceipt": {"outcome": "INCOMPLETE"}`,
		required: []string{"player", "location"},
	},
	"Carry": {
		raw:      person + "," + place + `, "carry": {"end_location": [1, 2]}`,
		want:     `"type": "CARRY",` + translatedPerson + "," + translatedPlace + `, "endLocation": {"x": 1, "y": 2}`,
		required: []string{"player", "location", "carry", "carry.end_location"},
	},
	"Dribble": {
		raw: person + "," + place + `, "dribble": {"outcome": {"id": 8, "name": "Complete"}, "nutmeg": true, "overrun": true, "no_touch": true}`,
		want: `"type": "DRIBBLE",` + translatedPerson + "," + translatedPlace + `,
			"dribble": {"outcome": "COMPLETE", "nutmeg": true, "overrun": true, "noTouch": true}`,
		required: []string{"player", "location", "dribble", "dribble.outcome"},
	},
	"Dribbled Past": {
		raw:      person + "," + place + `, "counterpress": true`,
		want:     `"type": "DRIBBLED_PAST",` + translatedPerson + "," + translatedPlace + `, "dribbledPast": {"counterpress": true}`,
		required: []string{"player", "location"},
	},
	"Shot": {
		raw: person + "," + place + `, "shot": {"statsbomb_xg": 0.5, "key_pass_id": "` + eventUUID + `", "end_location": [120, 41, 1.25],
			"type": {"id": 87, "name": "Open Play"}, "outcome": {"id": 98, "name": "Off T"}, "technique": {"id": 95, "name": "Volley"},
			"body_part": {"id": 37, "name": "Head"}, "first_time": true, "one_on_one": true, "open_goal": true, "aerial_won": true,
			"deflected": true, "redirect": true, "follows_dribble": true, "freeze_frame": [{"player": {"id": 8, "name": "Maya Melo"},
			"position": {"id": 1, "name": "Goalkeeper"}, "teammate": false, "location": [118, 40]}]}`,
		want: `"type": "SHOT",` + translatedPerson + "," + translatedPlace + `, "endLocation": {"x": 120, "y": 41, "z": 1.25}, "shot": {
			"type": "OPEN_PLAY", "outcome": "OFF_TARGET", "technique": "VOLLEY", "bodyPart": "HEAD", "firstTime": true, "oneOnOne": true,
			"openGoal": true, "aerialWon": true, "deflected": true, "redirect": true, "followsDribble": true, "players": [
			{"player": {"name": "Maya Melo"}, "position": "GOALKEEPER", "teammate": false, "location": {"x": 118, "y": 40}}]}`,
		required: []string{
			"player", "location", "shot", "shot.end_location", "shot.type", "shot.outcome", "shot.technique", "shot.body_part",
			"shot.freeze_frame.player", "shot.freeze_frame.position", "shot.freeze_frame.teammate", "shot.freeze_frame.location",
		},
	},
	"Goal Keeper": {
		raw: person + "," + place + `, "goalkeeper": {"type": {"id": 113, "name": "Shot Saved Off T"}, "outcome": {"id": 15, "name": "Success"},
			"position": {"id": 44, "name": "Set"}, "technique": {"id": 45, "name": "Diving"}, "body_part": {"id": 35, "name": "Both Hands"},
			"end_location": [3, 39]}`,
		want: `"type": "GOALKEEPER",` + translatedPerson + "," + translatedPlace + `, "endLocation": {"x": 3, "y": 39}, "goalkeeper": {
			"action": "SHOT_SAVED_OFF_TARGET", "outcome": "SUCCESS", "stance": "SET", "technique": "DIVING", "bodyPart": "BOTH_HANDS"}`,
		required: []string{"player", "goalkeeper", "goalkeeper.type"},
	},
	"Block": {
		raw: person + "," + place + `, "counterpress": true, "block": {"deflection": true, "offensive": true, "save_block": true}`,
		want: `"type": "BLOCK",` + translatedPerson + "," + translatedPlace + `,
			"block": {"deflection": true, "offensive": true, "saveBlock": true, "counterpress": true}`,
		required: []string{"player", "location"},
	},
	"Interception": {
		raw: person + "," + place + `, "counterpress": true, "interception": {"outcome": {"id": 13, "name": "Lost In Play"}}`,
		want: `"type": "INTERCEPTION",` + translatedPerson + "," + translatedPlace + `,
			"interception": {"outcome": "LOST_IN_PLAY", "counterpress": true}`,
		required: []string{"player", "location", "interception", "interception.outcome"},
	},
	"Clearance": {
		raw: person + "," + place + `, "clearance": {"body_part": {"id": 38, "name": "Left Foot"}, "aerial_won": true}`,
		want: `"type": "CLEARANCE",` + translatedPerson + "," + translatedPlace + `,
			"clearance": {"bodyPart": "LEFT_FOOT", "aerialWon": true}`,
		required: []string{"player", "location"},
	},
	"Ball Recovery": {
		raw: person + "," + place + `, "ball_recovery": {"offensive": true, "recovery_failure": true}`,
		want: `"type": "BALL_RECOVERY",` + translatedPerson + "," + translatedPlace + `,
			"ballRecovery": {"offensive": true, "failed": true}`,
		required: []string{"player", "location"},
	},
	"Duel": {
		raw: person + "," + place + `, "counterpress": true, "duel": {"type": {"id": 11, "name": "Tackle"}, "outcome": {"id": 4, "name": "Won"}}`,
		want: `"type": "DUEL",` + translatedPerson + "," + translatedPlace + `,
			"duel": {"type": "TACKLE", "outcome": "WON", "counterpress": true}`,
		required: []string{"player", "location", "duel", "duel.type"},
	},
	"50/50": {
		raw: person + "," + place + `, "counterpress": true, "50_50": {"outcome": {"id": 2, "name": "Success To Opposition"}}`,
		want: `"type": "FIFTY_FIFTY",` + translatedPerson + "," + translatedPlace + `,
			"fiftyFifty": {"outcome": "SUCCESS_TO_OPPOSITION", "counterpress": true}`,
		required: []string{"player", "location", "50_50", "50_50.outcome"},
	},
	"Pressure": {
		raw:      person + "," + place + `, "counterpress": true`,
		want:     `"type": "PRESSURE",` + translatedPerson + "," + translatedPlace + `, "pressure": {"counterpress": true}`,
		required: []string{"player", "location"},
	},
	"Shield": {
		raw:      person + "," + place,
		want:     `"type": "SHIELD",` + translatedPerson + "," + translatedPlace,
		required: []string{"player", "location"},
	},
	"Miscontrol": {
		raw:      person + "," + place + `, "miscontrol": {"aerial_won": true}`,
		want:     `"type": "MISCONTROL",` + translatedPerson + "," + translatedPlace + `, "miscontrol": {"aerialWon": true}`,
		required: []string{"player", "location"},
	},
	"Dispossessed": {
		raw:      person + "," + place,
		want:     `"type": "DISPOSSESSED",` + translatedPerson + "," + translatedPlace,
		required: []string{"player", "location"},
	},
	"Error": {
		raw:      person + "," + place,
		want:     `"type": "ERROR",` + translatedPerson + "," + translatedPlace,
		required: []string{"player", "location"},
	},
	"Foul Committed": {
		raw: person + "," + place + `, "counterpress": true, "foul_committed": {"type": {"id": 19, "name": "6 Seconds"},
			"card": {"id": 5, "name": "Red Card"}, "advantage": true, "penalty": true, "offensive": true}`,
		want: `"type": "FOUL_COMMITTED",` + translatedPerson + "," + translatedPlace + `, "foulCommitted": {
			"type": "SIX_SECONDS", "card": "RED", "advantage": true, "penalty": true, "offensive": true, "counterpress": true}`,
		required: []string{"player", "location"},
	},
	"Foul Won": {
		raw: person + "," + place + `, "foul_won": {"defensive": true, "advantage": true, "penalty": true}`,
		want: `"type": "FOUL_WON",` + translatedPerson + "," + translatedPlace + `,
			"foulWon": {"defensive": true, "advantage": true, "penalty": true}`,
		required: []string{"player", "location"},
	},
	"Offside": {
		raw:      person + "," + place,
		want:     `"type": "OFFSIDE",` + translatedPerson + "," + translatedPlace,
		required: []string{"player", "location"},
	},
	"Bad Behaviour": {
		raw:      person + `, "bad_behaviour": {"card": {"id": 7, "name": "Yellow Card"}}`,
		want:     `"type": "BAD_BEHAVIOUR",` + translatedPerson + `, "badBehaviour": {"card": "YELLOW"}`,
		required: []string{"player", "bad_behaviour", "bad_behaviour.card"},
	},
	"Own Goal Against": {
		raw:      person + "," + place,
		want:     `"type": "OWN_GOAL_AGAINST",` + translatedPerson + "," + translatedPlace,
		required: []string{"player", "location"},
	},
	"Own Goal For": {raw: place, want: `"type": "OWN_GOAL_FOR",` + translatedPlace},
	"Substitution": {
		raw: person + `, "substitution": {"replacement": {"id": 9, "name": "Lia Lopes"}, "outcome": {"id": 103, "name": "Tactical"}}`,
		want: `"type": "SUBSTITUTION",` + translatedPerson + `,
			"substitution": {"replacement": {"name": "Lia Lopes"}, "reason": "TACTICAL"}`,
		required: []string{"player", "substitution", "substitution.replacement"},
	},
	"Player Off": {
		raw:      person + `, "player_off": {"permanent": true}`,
		want:     `"type": "PLAYER_OFF",` + translatedPerson + `, "playerOff": {"permanent": true}`,
		required: []string{"player"},
	},
	"Player On": {raw: person, want: `"type": "PLAYER_ON",` + translatedPerson, required: []string{"player"}},
	"Starting XI": {
		raw: `"tactics": {"formation": 442, "lineup": [{` + person + `, "position": {"id": 23, "name": "Center Forward"}, "jersey_number": 10}]}`,
		want: `"type": "STARTING_XI", "tactics": {"formation": 442, "lineup": [{` + translatedPerson + `,
			"position": "CENTER_FORWARD", "jerseyNumber": 10}]}`,
		required: []string{
			"tactics", "tactics.formation", "tactics.lineup", "tactics.lineup.player", "tactics.lineup.position", "tactics.lineup.jersey_number",
		},
	},
	"Tactical Shift": {
		raw: `"tactics": {"formation": 3421, "lineup": [{` + person + `, "position": {"id": 25, "name": "Secondary Striker"}, "jersey_number": 9}]}`,
		want: `"type": "TACTICAL_SHIFT", "tactics": {"formation": 3421, "lineup": [{` + translatedPerson + `,
			"position": "SECONDARY_STRIKER", "jerseyNumber": 9}]}`,
		required: []string{
			"tactics", "tactics.formation", "tactics.lineup", "tactics.lineup.player", "tactics.lineup.position", "tactics.lineup.jersey_number",
		},
	},
	"Half Start": {
		raw:  `"half_start": {"late_video_start": true}`,
		want: `"type": "PERIOD_START", "periodStart": {"lateVideoStart": true}`,
	},
	"Half End": {
		raw:  `"half_end": {"early_video_end": true, "match_suspended": true}`,
		want: `"type": "PERIOD_END", "periodEnd": {"earlyVideoEnd": true, "matchSuspended": true}`,
	},
	"Injury Stoppage": {
		raw:  person + `, "injury_stoppage": {"in_chain": true}`,
		want: `"type": "INJURY_STOPPAGE",` + translatedPerson + `, "injuryStoppage": {"inChain": true}`,
	},
	"Referee Ball-Drop": {raw: place, want: `"type": "REFEREE_BALL_DROP",` + translatedPlace},
	"Camera On":         {raw: `"off_camera": false`, want: `"type": "CAMERA_ON"`},
	"Camera off":        {raw: `"off_camera": false`, want: `"type": "CAMERA_OFF"`},
}

func TestEachEventTypeTranslates(t *testing.T) {
	t.Parallel()

	for name, tt := range typeCases {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			var want map[string]any
			if err := json.Unmarshal([]byte("{"+translatedCommon+","+tt.want+"}"), &want); err != nil {
				t.Fatal(err)
			}

			got, err := translateOne(t, rawEvent(t, name, tt.raw))
			if err != nil {
				t.Fatal(err)
			}

			if !reflect.DeepEqual(got, want) {
				t.Errorf("translated\n%s\nwant\n%s", encode(t, got), encode(t, want))
			}
		})
	}
}

func TestEveryTypeOfTheContractHasACase(t *testing.T) {
	t.Parallel()

	translated := map[string]bool{}

	for name, tt := range typeCases {
		event, err := translateOne(t, rawEvent(t, name, tt.raw))
		if err != nil {
			t.Fatal(err)
		}

		kind, _ := event["type"].(string)
		translated[kind] = true
	}

	var contracted struct {
		Properties struct {
			Type struct {
				Enum []string `json:"enum"`
			} `json:"type"`
		} `json:"properties"`
	}
	if err := json.Unmarshal(read(t, eventSchema), &contracted); err != nil {
		t.Fatal(err)
	}

	if want := slices.Sorted(slices.Values(contracted.Properties.Type.Enum)); !slices.Equal(sortedKeys(translated), want) {
		t.Errorf("the cases give the types %q, want %q", sortedKeys(translated), want)
	}
}

func TestAMissingFieldRefusesTheMatchOnlyWhenItsTypeRequiresIt(t *testing.T) {
	t.Parallel()

	for name, tt := range typeCases {
		for _, path := range pathsOf("", rawEvent(t, name, tt.raw)) {
			if isCommon(path) {
				continue
			}

			t.Run(name+" without "+path, func(t *testing.T) {
				t.Parallel()

				raw := rawEvent(t, name, tt.raw)
				remove(raw, strings.Split(path, "."))

				got, err := translateOne(t, raw)

				if slices.Contains(tt.required, path) {
					expectRefusal(t, nil, err)
				} else if err != nil {
					t.Errorf("Translate() = %v, want the event without it, got %v", err, got)
				}
			})
		}
	}
}

func TestEachNameOfTheSpecificationTranslates(t *testing.T) {
	t.Parallel()

	for _, tt := range nameCases {
		for name, want := range tt.names {
			raw := rawEvent(t, tt.event, typeCases[tt.event].raw)
			put(raw, strings.Split(tt.field, "."), map[string]any{"id": 1, "name": name})

			got, err := translateOne(t, raw)
			if err != nil {
				t.Errorf("%s %s %q: %v", tt.event, tt.field, name, err)

				continue
			}

			if value := lookUp(got, strings.Split(tt.want, ".")); value != want {
				t.Errorf("%s %s %q = %v, want %s", tt.event, tt.field, name, value, want)
			}
		}

		raw := rawEvent(t, tt.event, typeCases[tt.event].raw)
		put(raw, strings.Split(tt.field, "."), map[string]any{"id": 1, "name": "Something New"})

		_, err := translateOne(t, raw)
		expectRefusal(t, nil, err)
	}
}

func rawEvent(t *testing.T, eventType, fields string) map[string]any {
	t.Helper()

	var raw map[string]any
	if err := json.Unmarshal([]byte(`{"id": "`+eventUUID+`", "index": 1, `+commonFields+`, `+fields+`}`), &raw); err != nil {
		t.Fatal(err)
	}

	raw["type"] = map[string]any{"id": 1, "name": eventType}

	return raw
}

func translateOne(t *testing.T, raw map[string]any) (map[string]any, error) {
	t.Helper()

	events, err := statsbomb.Translate(replayID, testReferences, encode(t, []any{raw}), nil)
	if err != nil {
		return nil, err
	}

	var event map[string]any
	if err := matchEventSchema(t).Decode(encode(t, events[0]), &event); err != nil {
		t.Errorf("the event is outside the contract: %v", err)
	}

	return event, nil
}

func matchEventSchema(t *testing.T) *contract.Schema {
	t.Helper()

	return schema(t, eventSchema)
}

func isCommon(path string) bool {
	field, _, _ := strings.Cut(path, ".")

	return slices.Contains([]string{"id", "index", "period", "timestamp", "minute", "second", "team", "type"}, field) ||
		strings.HasSuffix(path, ".id") || strings.HasSuffix(path, ".name")
}

func pathsOf(prefix string, value any) []string {
	var paths []string

	switch value := value.(type) {
	case map[string]any:
		for key, member := range value {
			paths = append(paths, prefix+key)
			paths = append(paths, pathsOf(prefix+key+".", member)...)
		}
	case []any:
		if _, isObject := value[0].(map[string]any); isObject {
			return pathsOf(prefix, value[0])
		}
	}

	return paths
}

func holder(value any, path []string) map[string]any {
	if list, isList := value.([]any); isList {
		value = list[0]
	}

	object, _ := value.(map[string]any)
	if len(path) == 1 {
		return object
	}

	return holder(object[path[0]], path[1:])
}

func remove(value map[string]any, path []string) {
	delete(holder(value, path), path[len(path)-1])
}

func put(value map[string]any, path []string, member any) {
	holder(value, path)[path[len(path)-1]] = member
}

func lookUp(value map[string]any, path []string) any {
	return holder(value, path)[path[len(path)-1]]
}
