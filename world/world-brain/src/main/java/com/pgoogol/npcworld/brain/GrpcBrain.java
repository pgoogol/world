package com.pgoogol.npcworld.brain;

import com.pgoogol.npcworld.brain.proto.BrainGrpc;
import com.pgoogol.npcworld.brain.proto.Fork;
import com.pgoogol.npcworld.brain.proto.NpcAction;
import com.pgoogol.npcworld.brain.proto.StepRequest;
import com.pgoogol.npcworld.brain.proto.StepResponse;
import com.pgoogol.npcworld.core.Action;
import com.pgoogol.npcworld.core.Brain;
import com.pgoogol.npcworld.core.NpcView;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;

/**
 * Asks the brains server for actions: one blocking {@code Step} call per tick.
 *
 * <p>Stage 4: one server serves several copies of a world. This brain talks for run 0, the main world;
 * {@link #trial} gives a brain for another run that starts as a copy of run 0's brains.
 */
public final class GrpcBrain implements Brain, AutoCloseable {

    private final ManagedChannel channel;
    private final boolean ownsChannel;
    private final BrainGrpc.BrainBlockingStub stub;
    private final long runId;
    private final List<Integer> retiredNpcIds = new ArrayList<>();
    // Runs that are over, shared by every brain on this channel; any next request carries them.
    private final Queue<Long> finishedRuns;
    private Fork pendingFork;

    public GrpcBrain(ManagedChannel channel) {
        this(channel, true, BrainGrpc.newBlockingStub(channel), 0, null, new ConcurrentLinkedQueue<>());
    }

    private GrpcBrain(ManagedChannel channel, boolean ownsChannel, BrainGrpc.BrainBlockingStub stub, long runId,
            Fork fork, Queue<Long> finishedRuns) {
        this.channel = channel;
        this.ownsChannel = ownsChannel;
        this.stub = stub;
        this.runId = runId;
        this.pendingFork = fork;
        this.finishedRuns = finishedRuns;
    }

    /** Connects without TLS: both processes run on the same machine. */
    public static GrpcBrain connect(String address) {
        return new GrpcBrain(Grpc.newChannelBuilder(address, InsecureChannelCredentials.create()).build());
    }

    /**
     * A brain for another run on the same server. Its first request asks the server to start the run as
     * a copy of {@code fromRunId}'s brains as they are at that moment, reseeded with {@code seed}.
     */
    public GrpcBrain trial(long trialRunId, long fromRunId, long seed) {
        if (trialRunId == 0) {
            throw new IllegalArgumentException("Run 0 is the main world");
        }
        Fork fork = Fork.newBuilder().setFromRunId(fromRunId).setSeed(seed).build();
        return new GrpcBrain(channel, false, stub, trialRunId, fork, finishedRuns);
    }

    /** This run is over: the server may drop its brains. Sent with the next request of any run. */
    public void finish() {
        finishedRuns.add(runId);
    }

    public long runId() {
        return runId;
    }

    @Override
    public Map<Integer, Action> decide(long tick, List<NpcView> views) {
        StepRequest.Builder request = ProtoMapper.toRequest(tick, views, retiredNpcIds).toBuilder().setRunId(runId);
        if (pendingFork != null) {
            request.setFork(pendingFork);
            pendingFork = null;
        }
        Long finished;
        while ((finished = finishedRuns.poll()) != null) {
            request.addFinishedRunIds(finished);
        }
        StepResponse response = stub.step(request.build());
        retiredNpcIds.clear();

        Map<Integer, Action> actions = new HashMap<>();
        for (NpcAction npcAction : response.getActionsList()) {
            Action action = ProtoMapper.fromProto(npcAction.getNpcId(), npcAction.getAction());
            if (actions.put(npcAction.getNpcId(), action) != null) {
                throw new BrainProtocolException("Brain sent two actions for NPC " + npcAction.getNpcId());
            }
        }
        for (NpcView view : views) {
            if (!actions.containsKey(view.npcId())) {
                throw new BrainProtocolException("Brain sent no action for NPC " + view.npcId());
            }
        }
        if (actions.size() != views.size()) {
            throw new BrainProtocolException("Brain sent actions for NPCs that were not in the request");
        }
        return actions;
    }

    /** Sent with the next {@code Step}, so the tick still costs a single call. */
    @Override
    public void npcsRetired(List<Integer> npcIds) {
        retiredNpcIds.addAll(npcIds);
    }

    /** Closes the connection; a trial brain leaves it open for the others. */
    @Override
    public void close() throws InterruptedException {
        if (!ownsChannel) {
            return;
        }
        channel.shutdown();
        if (!channel.awaitTermination(5, TimeUnit.SECONDS)) {
            channel.shutdownNow();
        }
    }
}
