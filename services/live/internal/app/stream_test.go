// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package app_test

import (
	"bufio"
	"context"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"math"
	"net"
	"net/http"
	"slices"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"testing/synctest"
	"time"

	"github.com/coder/websocket"
	"go.opentelemetry.io/otel/propagation"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/app"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	liveContract = "../../../../contracts/live/openapi.yaml"

	keptReplay domain.ReplayID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9"
)

func TestAViewerSeesTheReplayFromItsSnapshotToItsEnd(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		id := stage.create(t, testsupport.EventTime{Period: 1}, testsupport.EventTime{Period: 1, Time: 3000}, testsupport.EventTime{Period: 1, Time: 5000})

		viewer := watch(t, stage.server, id, "")
		viewer.expect(t, "SNAPSHOT 0-0", "EVENT 1 0-0")
		synctest.Wait()
		stage.clock.Advance(3 * time.Second)
		viewer.expect(t, "EVENT 2 0-0")
		viewer.leave(t)
		stage.awaitState(t, id, domain.ReplayPaused)

		stage.clock.Advance(time.Minute)

		back := watch(t, stage.server, id, "?after=1")
		back.expect(t, "SNAPSHOT 0-0", "EVENT 2 0-0")
		stage.awaitState(t, id, domain.ReplayPlaying)
		synctest.Wait()
		stage.clock.Advance(2 * time.Second)
		back.expect(t, "EVENT 3 0-0", "STATE COMPLETED")

		if got := back.received(); slices.Contains(got, "EVENT 1 0-0") || !strings.HasPrefix(got[0], "SNAPSHOT") {
			t.Errorf("the viewer that has the event 1 received %q, want the snapshot first and not that event", got)
		}
	})
}

func TestAViewerIsToldTheEndOfAnAbandonedReplay(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		id := stage.create(t, testsupport.EventTime{Period: 1}, testsupport.EventTime{Period: 1, Time: 3_000_000})

		viewer := watch(t, stage.server, id, "")
		viewer.expect(t, "EVENT 1 0-0")
		viewer.leave(t)
		stage.awaitState(t, id, domain.ReplayPaused)

		stage.clock.Advance(10*time.Minute - time.Millisecond)
		synctest.Wait()
		stage.awaitState(t, id, domain.ReplayPaused)

		stage.clock.Advance(time.Millisecond)
		stage.awaitState(t, id, domain.ReplayEnded)

		late := watch(t, stage.server, id, "")
		late.expect(t, "SNAPSHOT 0-0", "EVENT 1 0-0")

		if state := late.stateOfSnapshot(t); state != domain.ReplayEnded {
			t.Errorf("the snapshot says %s, want %s", state, domain.ReplayEnded)
		}
	})
}

func TestEachEventComesWithTheScoreboardUpToIt(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.keep(t)
		stage.publish(t, quiet(1), goal(2, 1, domain.SideHome), quiet(3), goal(4, 1, domain.SideAway))

		viewer := watch(t, stage.server, keptReplay, "")
		viewer.expect(t, "SNAPSHOT 1-1", "EVENT 1 0-0", "EVENT 2 1-0", "EVENT 3 1-0", "EVENT 4 1-1")

		stage.publish(t, goal(6, 5, domain.SideHome), goal(5, 1, domain.SideHome), quiet(7))
		viewer.expect(t, "EVENT 6 1-1 (1-0)", "EVENT 5 2-1", "EVENT 7 2-1 (1-0)")

		watch(t, stage.server, keptReplay, "?after=6").expect(t, "SNAPSHOT 2-1 (1-0)", "EVENT 7 2-1 (1-0)")
	})
}

func TestAViewerThatComesBackReceivesEverythingItMissed(t *testing.T) {
	t.Parallel()

	for _, tt := range []struct{ stored, after int }{{199, 0}, {200, 0}, {201, 0}, {450, 0}, {450, 250}, {450, 449}, {450, 450}, {3, math.MaxInt32}} {
		t.Run(fmt.Sprintf("%d of %d", tt.after, tt.stored), func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				stage := newStage(t)
				stage.keep(t)

				var want []string

				for index := range tt.stored {
					stage.publish(t, quiet(index+1))

					if index+1 > tt.after {
						want = append(want, fmt.Sprintf("EVENT %d 0-0", index+1))
					}
				}

				viewer := watch(t, stage.server, keptReplay, fmt.Sprintf("?after=%d", tt.after))
				viewer.expect(t, "SNAPSHOT 0-0")
				synctest.Wait()
				stage.publish(t, quiet(1000))
				viewer.expect(t, "EVENT 1000 0-0")

				if got, want := viewer.received()[1:], append(want, "GAP 0", "EVENT 1000 0-0"); !slices.Equal(got, want) {
					t.Errorf("received %q, want %q", got, want)
				}
			})
		})
	}
}

func TestNoEventIsLostBetweenTheStoreAndTheLiveOnes(t *testing.T) {
	t.Parallel()

	for name, meanwhile := range map[string][]domain.MatchEvent{
		"while the store is read":              {quiet(5), quiet(6)},
		"a late one of a smaller index":        {goal(3, 1, domain.SideHome)},
		"a late one between newer ones":        {quiet(6), quiet(3), quiet(5)},
		"an event already shown, stored again": {quiet(4), quiet(5)},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			for _, moment := range []string{"before", "after"} {
				synctest.Test(t, func(t *testing.T) {
					stage := newStage(t)
					stage.keep(t)
					stage.publish(t, quiet(1), quiet(2), quiet(4))
					stage.events.during(moment, func() { stage.publish(t, meanwhile...) })

					viewer := watch(t, stage.server, keptReplay, "?after=2")
					for _, event := range append(meanwhile, quiet(4)) {
						viewer.expectEvent(t, event.Index)
					}
				})
			}
		})
	}
}

func TestAnEventStoredBetweenTwoPagesOfTheStoreIsNotLost(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.keep(t)

		const late, last = 3, 450

		for index := 1; index <= last; index++ {
			if index != late {
				stage.publish(t, quiet(index))
			}
		}

		stage.events.during("after", func() { stage.publish(t, quiet(late)) })

		viewer := watch(t, stage.server, keptReplay, "")
		for index := 1; index <= last; index++ {
			viewer.expectEvent(t, index)
		}
	})
}

func TestEveryViewerGetsEveryEventThatIsStoredWhileItConnects(t *testing.T) {
	t.Parallel()

	stage := newStage(t)
	stage.keep(t)

	const total = 120

	order := testsupport.Rand(t).Perm(total)

	var publishing sync.WaitGroup

	publishing.Go(func() {
		for _, position := range order {
			if err := stage.publisher.Publish(t.Context(), quiet(position+1)); err != nil {
				t.Error(err)
			}
		}
	})

	var viewers []*viewer
	for range 8 {
		viewers = append(viewers, watch(t, stage.server, keptReplay, ""))
	}

	publishing.Wait()

	for _, viewer := range viewers {
		for index := range total {
			viewer.expectEvent(t, index+1)
		}
	}
}

func TestAMessageFromTheBrowserClosesItsStreamAlone(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		id := stage.create(t, testsupport.EventTime{Period: 1}, testsupport.EventTime{Period: 1, Time: 60_000})
		speaker := watch(t, stage.server, id, "")
		speaker.expect(t, "SNAPSHOT 0-0", "EVENT 1 0-0")

		if err := speaker.conn.Write(t.Context(), websocket.MessageText, []byte(`{"pause": true}`)); err != nil {
			t.Fatal(err)
		}

		speaker.expectClosed(t, websocket.StatusPolicyViolation)
		stage.awaitState(t, id, domain.ReplayPaused)
	})
}

func TestASlowBrowserIsDisconnectedAndTheOthersGoOn(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.keep(t)

		slow, other := dial(t, stage.server, keptReplay, ""), watch(t, stage.server, keptReplay, "")
		other.expect(t, "SNAPSHOT 0-0")

		for index := range 600 {
			stage.publish(t, quiet(index+1))
			synctest.Wait()
		}

		other.expectEvent(t, 600)
		slow.read(t)
		slow.expectClosed(t, websocket.StatusTryAgainLater)

		last := 0
		for received := slow.received(); slices.Contains(received, fmt.Sprintf("EVENT %d 0-0", last+1)); {
			last++
		}

		again := watch(t, stage.server, keptReplay, fmt.Sprintf("?after=%d", last))
		for index := last; index < 600; index++ {
			again.expectEvent(t, index+1)
		}
	})
}

func TestABrowserThatVanishedNoLongerCountsAsAViewer(t *testing.T) {
	t.Parallel()

	for name, reads := range map[string]bool{"it takes nothing": false, "it never answers": true} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				stage := newStage(t)
				id := stage.create(t, testsupport.EventTime{Period: 1}, testsupport.EventTime{Period: 1, Time: 60_000})
				silent := openSilently(t, stage.server, id)

				if reads {
					go func() { _, _ = io.Copy(io.Discard, silent) }()
				}

				stage.awaitState(t, id, domain.ReplayPlaying)
				testsupport.Eventually(t, time.Minute, func(context.Context) error { return stage.stateIs(id, domain.ReplayPaused) })
			})
		})
	}
}

func TestAnIdleViewerStaysConnectedUntilTheReplayExpires(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.keep(t)
		viewer := watch(t, stage.server, keptReplay, "")
		viewer.expect(t, "SNAPSHOT 0-0")

		<-time.After(time.Hour)
		stage.publish(t, quiet(1))
		viewer.expect(t, "EVENT 1 0-0")

		stage.clock.Advance(24 * time.Hour)
		viewer.expectClosed(t, websocket.StatusNormalClosure)
	})
}

func TestAStreamWhoseStoreIsOutAsksTheBrowserToComeBack(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.keep(t)
		stage.publish(t, quiet(1))
		stage.events.Stop()

		watch(t, stage.server, keptReplay, "").expectClosed(t, websocket.StatusTryAgainLater)

		stage.events.Start()
		stage.events.during("before", stage.events.Stop)

		half := watch(t, stage.server, keptReplay, "")
		half.expectClosed(t, websocket.StatusTryAgainLater)
		half.expect(t, "SNAPSHOT 0-0")

		stage.events.Start()
		watch(t, stage.server, keptReplay, "").expect(t, "EVENT 1 0-0")

		if log := stage.log.String(); strings.Contains(log, string(keptReplay)) {
			t.Errorf("the log has the id of the Replay: %s", log)
		}
	})
}

func TestOnlyTheWebOpensAStream(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.keep(t)

		for name, options := range map[string]*websocket.DialOptions{
			"a foreign origin": {HTTPHeader: http.Header{"Origin": {"http://evil.example"}}},
			"no origin":        {},
			"an unknown host":  {HTTPHeader: http.Header{"Origin": {settings.Access.WebOrigin}}, Host: "evil.example"},
		} {
			options.HTTPClient = stage.server.client

			conn, response, err := websocket.Dial(t.Context(), streamURL(keptReplay, ""), options)
			if err == nil {
				_ = conn.CloseNow()
			}

			if err == nil || response.StatusCode != http.StatusBadRequest || response.Header.Get("Content-Type") != "application/problem+json" {
				t.Errorf("a stream from %s = %v, %v, want a Problem with %d", name, response, err, http.StatusBadRequest)
			}
		}
	})
}

func TestShutdownIsQuickWithABrowserThatDoesNotAnswer(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.keep(t)
		polite := watch(t, stage.server, keptReplay, "")
		polite.expect(t, "SNAPSHOT 0-0")
		openSilently(t, stage.server, keptReplay)
		synctest.Wait()

		started := time.Now()
		if err := stage.service.Shutdown(context.WithoutCancel(t.Context())); err != nil {
			t.Errorf("Shutdown() = %v", err)
		}

		if took := time.Since(started); took > 3*time.Second {
			t.Errorf("Shutdown() took %v, want at most 3s", took)
		}

		polite.expectClosed(t, websocket.StatusGoingAway)
		watch(t, stage.server, keptReplay, "").expectClosed(t, websocket.StatusGoingAway)
	})
}

type stage struct {
	clock        *testsupport.FakeClock
	matches      *testsupport.FakeMatchSource
	results      *testsupport.FakeMatchResultSource
	replays      *hangingReplays
	events       *watchedStore
	publisher    *testsupport.FakeMatchEventPublisher
	subscription *watchedSubscription
	retries      *testsupport.FakeRetryQueue
	deadLetters  *testsupport.FakeDeadLetterQueue
	service      *app.Service
	server       *pipeServer
	log          *lockedLog
}

func newStage(t *testing.T) *stage {
	t.Helper()

	return newStageWith(t, settings)
}

func newStageWith(t *testing.T, settings app.Settings) *stage {
	t.Helper()

	clock := testsupport.NewFakeClock(time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC))
	s := &stage{
		clock: clock, matches: testsupport.NewFakeMatchSource(), results: testsupport.NewFakeMatchResultSource(),
		replays:   &hangingReplays{FakeReplayStore: testsupport.NewFakeReplayStore(clock)},
		events:    &watchedStore{FakeMatchEventStore: testsupport.NewFakeMatchEventStore(clock)},
		publisher: testsupport.NewFakeMatchEventPublisher(clock), deadLetters: testsupport.NewFakeDeadLetterQueue(),
		retries: testsupport.NewFakeRetryQueue(), log: &lockedLog{},
	}
	s.subscription = &watchedSubscription{MatchEventSubscription: testsupport.NewFakeMatchEventSubscription(s.publisher, s.retries)}
	s.start(t, settings)

	return s
}

func (s *stage) start(t *testing.T, settings app.Settings) {
	t.Helper()

	svc, err := app.New(t.Context(), s.log, app.Ports{
		Readiness: testsupport.NewFakeReadinessCheck(), Matches: s.matches, Results: s.results, Replays: s.replays, Events: s.events,
		Publisher: s.publisher, Subscription: s.subscription, Retries: s.retries, DeadLetters: s.deadLetters, Clock: s.clock,
		IDs: &testsupport.FakeReplayIDGenerator{},
	}, settings)
	if err != nil {
		t.Fatalf("app.New: %v", err)
	}

	t.Cleanup(func() { _ = svc.Shutdown(context.WithoutCancel(t.Context())) })

	s.service, s.server = svc, serveOnPipe(t, svc)
}

func (s *stage) restart(t *testing.T) {
	t.Helper()

	if err := s.service.Shutdown(context.WithoutCancel(t.Context())); err != nil {
		t.Fatalf("shutdown: %v", err)
	}

	s.start(t, settings)
	synctest.Wait()
}

func (s *stage) create(t *testing.T, times ...testsupport.EventTime) domain.ReplayID {
	t.Helper()
	s.matches.Link(t, linkedMatch, "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d")
	s.matches.IngestEventsAt(t, linkedMatch, times...)

	return request(t, s.service, http.MethodPost, "/replays", fmt.Sprintf(`{"match": %q}`, linkedMatch)).ID
}

func (s *stage) keep(t *testing.T) {
	t.Helper()

	kept := domain.Replay{ID: keptReplay, State: domain.ReplayCompleted, ExpiresAt: s.clock.Now().Add(24 * time.Hour)}
	if err := s.replays.Create(t.Context(), kept); err != nil {
		t.Fatal(err)
	}
}

func (s *stage) publish(t *testing.T, events ...domain.MatchEvent) {
	t.Helper()

	for _, event := range events {
		settled := s.subscription.nextSettled()

		if err := s.publisher.Publish(t.Context(), event); err != nil {
			t.Error(err)
		}

		<-settled
	}
}

func (s *stage) retryAfter(t *testing.T, delay time.Duration) {
	t.Helper()

	settled := s.subscription.nextSettled()

	s.clock.Advance(delay)
	<-settled
}

func (s *stage) stateIs(id domain.ReplayID, want domain.ReplayState) error {
	replay, err := s.replays.Get(context.Background(), id)
	if err != nil || replay.State != want {
		return fmt.Errorf("the Replay is %s, %w, want %s", replay.State, err, want)
	}

	return nil
}

func (s *stage) awaitState(t *testing.T, id domain.ReplayID, want domain.ReplayState) {
	t.Helper()
	testsupport.Eventually(t, replayTimeout, func(context.Context) error { return s.stateIs(id, want) })
}

func quiet(index int) domain.MatchEvent {
	return domain.MatchEvent{Replay: keptReplay, Index: index, TotalEvents: 5000, Period: 1, Type: domain.EventPeriodEnd, Team: domain.SideHome}
}

func goal(index, period int, team domain.Side) domain.MatchEvent {
	event := quiet(index)
	event.Period, event.Type, event.Team = period, domain.EventOwnGoalFor, team

	return event
}

type watchedSubscription struct {
	domain.MatchEventSubscription

	mu      sync.Mutex
	settled chan struct{}
}

func (s *watchedSubscription) nextSettled() <-chan struct{} {
	s.mu.Lock()
	defer s.mu.Unlock()

	s.settled = make(chan struct{})

	return s.settled
}

func (s *watchedSubscription) Receive(ctx context.Context, stage domain.DeliveryStage, settle func(ctx context.Context, delivery domain.Delivery) error) error {
	carrier := propagation.MapCarrier{"traceparent": knownTraceparent}

	return s.MatchEventSubscription.Receive(ctx, stage, func(ctx context.Context, delivery domain.Delivery) error {
		err := settle(propagation.TraceContext{}.Extract(ctx, carrier), delivery)

		s.mu.Lock()
		defer s.mu.Unlock()

		if s.settled != nil {
			close(s.settled)
			s.settled = nil
		}

		return err
	})
}

type watchedStore struct {
	*testsupport.FakeMatchEventStore

	mu     sync.Mutex
	moment string
	hook   func()

	hidesIndexes atomic.Bool
}

func (s *watchedStore) during(moment string, hook func()) {
	s.mu.Lock()
	defer s.mu.Unlock()

	s.moment, s.hook = moment, hook
}

func (s *watchedStore) run(moment string) {
	s.mu.Lock()

	hook := s.hook
	if hook != nil && s.moment == moment {
		s.hook = nil
	} else {
		hook = nil
	}

	s.mu.Unlock()

	if hook != nil {
		hook()
	}
}

func (s *watchedStore) Store(ctx context.Context, event domain.MatchEvent, expiresAt time.Time) (bool, error) {
	s.run("storing")

	return s.FakeMatchEventStore.Store(ctx, event, expiresAt)
}

func (s *watchedStore) StoredIndexes(ctx context.Context, replay domain.ReplayID) ([]int, error) {
	if s.hidesIndexes.Load() {
		return nil, domain.DependencyUnavailable(errNotAsked)
	}

	return s.FakeMatchEventStore.StoredIndexes(ctx, replay)
}

func (s *watchedStore) ScoreboardEvents(ctx context.Context, replay domain.ReplayID, last int) ([]domain.MatchEvent, error) {
	s.run("before the scoreboard")

	events, err := s.FakeMatchEventStore.ScoreboardEvents(ctx, replay, last)

	s.run("after the scoreboard")

	return events, err
}

func (s *watchedStore) Events(ctx context.Context, replay domain.ReplayID, first, last, limit int) ([]domain.MatchEvent, error) {
	if first < 1 || first > math.MaxInt32 {
		return nil, fmt.Errorf("%d does not fit the column of the index", first)
	}

	s.run("before")

	events, err := s.FakeMatchEventStore.Events(ctx, replay, first, last, limit)

	s.run("after")

	return events, err
}

type lockedLog struct {
	mu  sync.Mutex
	log strings.Builder
}

func (l *lockedLog) Write(line []byte) (int, error) {
	l.mu.Lock()
	defer l.mu.Unlock()

	return l.log.Write(line)
}

func (l *lockedLog) String() string {
	l.mu.Lock()
	defer l.mu.Unlock()

	return l.log.String()
}

type pipeServer struct {
	connections chan net.Conn
	closed      chan struct{}
	client      *http.Client
}

func serveOnPipe(t *testing.T, svc *app.Service) *pipeServer {
	t.Helper()

	pipe := &pipeServer{connections: make(chan net.Conn), closed: make(chan struct{})}
	transport := &http.Transport{DialContext: func(ctx context.Context, _, _ string) (net.Conn, error) { return pipe.dial(ctx) }}
	pipe.client = &http.Client{Transport: transport}
	server := &http.Server{Handler: svc.Handler, ReadHeaderTimeout: time.Second}
	served := make(chan struct{})

	go func() {
		defer close(served)

		_ = server.Serve(pipe)
	}()

	t.Cleanup(func() {
		transport.CloseIdleConnections()

		_ = server.Close()
		<-served
	})

	return pipe
}

func (p *pipeServer) dial(ctx context.Context) (net.Conn, error) {
	client, server := net.Pipe()

	select {
	case p.connections <- server:
		return client, nil
	case <-p.closed:
		return nil, net.ErrClosed
	case <-ctx.Done():
		return nil, ctx.Err()
	}
}

func (p *pipeServer) Accept() (net.Conn, error) {
	select {
	case connection := <-p.connections:
		return connection, nil
	case <-p.closed:
		return nil, net.ErrClosed
	}
}

func (p *pipeServer) Close() error {
	close(p.closed)

	return nil
}

func (p *pipeServer) Addr() net.Addr { return &net.TCPAddr{} }

func openSilently(t *testing.T, server *pipeServer, id domain.ReplayID) net.Conn {
	t.Helper()

	conn, err := server.dial(t.Context())
	if err != nil {
		t.Fatal(err)
	}

	t.Cleanup(func() { _ = conn.Close() })

	if _, err := fmt.Fprintf(conn, "GET /replays/%s/stream HTTP/1.1\r\nHost: %s\r\nOrigin: %s\r\nConnection: Upgrade\r\nUpgrade: websocket\r\n"+
		"Sec-WebSocket-Version: 13\r\nSec-WebSocket-Key: %s\r\n\r\n", id, settings.Access.Hosts[0], settings.Access.WebOrigin,
		base64.StdEncoding.EncodeToString([]byte("the sample nonce"))); err != nil {
		t.Fatal(err)
	}

	response, err := http.ReadResponse(bufio.NewReader(conn), nil)
	if err != nil || response.StatusCode != http.StatusSwitchingProtocols {
		t.Fatalf("handshake = %v, %v", response, err)
	}

	return conn
}

type viewer struct {
	conn   *websocket.Conn
	schema *contract.Schema
	done   chan struct{}

	mu       sync.Mutex
	messages []replayMessage
	err      error
}

type replayMessage struct {
	Type       string              `json:"type"`
	State      domain.ReplayState  `json:"state"`
	Event      struct{ Index int } `json:"event"`
	Scoreboard struct {
		Home, Away      int
		PenaltyShootout *struct{ Home, Away int }
	} `json:"scoreboard"`
	MissingEvents int `json:"missingEvents"`
}

func (m replayMessage) String() string {
	score := fmt.Sprintf("%d-%d", m.Scoreboard.Home, m.Scoreboard.Away)
	if shootout := m.Scoreboard.PenaltyShootout; shootout != nil {
		score += fmt.Sprintf(" (%d-%d)", shootout.Home, shootout.Away)
	}

	switch m.Type {
	case "EVENT":
		return fmt.Sprintf("EVENT %d %s", m.Event.Index, score)
	case "STATE":
		return "STATE " + string(m.State)
	case "GAP":
		return fmt.Sprintf("GAP %d", m.MissingEvents)
	default:
		return m.Type + " " + score
	}
}

func streamURL(id domain.ReplayID, query string) string {
	return "ws://" + settings.Access.Hosts[0] + "/replays/" + string(id) + "/stream" + query
}

func dial(t *testing.T, server *pipeServer, id domain.ReplayID, query string) *viewer {
	t.Helper()

	conn, _, err := websocket.Dial(t.Context(), streamURL(id, query), &websocket.DialOptions{
		HTTPClient: server.client, HTTPHeader: http.Header{"Origin": {settings.Access.WebOrigin}},
	})
	if err != nil {
		t.Fatalf("open the stream: %v", err)
	}

	conn.SetReadLimit(-1)
	t.Cleanup(func() { _ = conn.CloseNow() })

	schema, err := contract.LoadComponent(liveContract, "ReplayMessage")
	if err != nil {
		t.Fatal(err)
	}

	return &viewer{conn: conn, schema: schema, done: make(chan struct{})}
}

func watch(t *testing.T, server *pipeServer, id domain.ReplayID, query string) *viewer {
	t.Helper()

	v := dial(t, server, id, query)
	v.read(t)

	return v
}

func (v *viewer) read(t *testing.T) {
	t.Helper()

	go func() {
		defer close(v.done)

		for v.readOne(t) == nil {
			continue
		}
	}()
}

func (v *viewer) readOne(t *testing.T) error {
	t.Helper()

	_, content, err := v.conn.Read(context.Background())

	var message replayMessage
	if err == nil {
		if refused := v.schema.Decode(content, &json.RawMessage{}); refused != nil {
			t.Errorf("the message %s is outside the contract: %v", content, refused)
		}

		if refused := json.Unmarshal(content, &message); refused != nil {
			t.Errorf("read %s: %v", content, refused)
		}
	}

	v.mu.Lock()
	defer v.mu.Unlock()

	if err == nil {
		v.messages = append(v.messages, message)
	}

	v.err = err

	return err
}

func (v *viewer) received() []string {
	v.mu.Lock()
	defer v.mu.Unlock()

	received := make([]string, 0, len(v.messages))
	for _, message := range v.messages {
		received = append(received, message.String())
	}

	return received
}

func (v *viewer) stateOfSnapshot(t *testing.T) domain.ReplayState {
	t.Helper()

	v.mu.Lock()
	defer v.mu.Unlock()

	return v.messages[0].State
}

func (v *viewer) expect(t *testing.T, want ...string) {
	t.Helper()

	testsupport.Eventually(t, replayTimeout, func(context.Context) error {
		received := v.received()
		for _, message := range want {
			if !slices.Contains(received, message) {
				return fmt.Errorf("received %q, want %q", received, message)
			}
		}

		return nil
	})
}

func (v *viewer) expectEvent(t *testing.T, index int) {
	t.Helper()

	testsupport.Eventually(t, replayTimeout, func(context.Context) error {
		v.mu.Lock()
		defer v.mu.Unlock()

		if !slices.ContainsFunc(v.messages, func(message replayMessage) bool { return message.Event.Index == index }) {
			return fmt.Errorf("the event %d did not come among %v", index, v.messages)
		}

		return nil
	})
}

func (v *viewer) expectClosed(t *testing.T, want websocket.StatusCode) {
	t.Helper()

	select {
	case <-v.done:
	case <-time.After(replayTimeout):
		t.Fatalf("the stream is open, want it closed with %v", want)
	}

	var closed websocket.CloseError
	if !errors.As(v.err, &closed) || closed.Code != want {
		t.Errorf("the stream ended by %v, want it closed with %v", v.err, want)
	}
}

func (v *viewer) leave(t *testing.T) {
	t.Helper()

	_ = v.conn.CloseNow()
	<-v.done
}
