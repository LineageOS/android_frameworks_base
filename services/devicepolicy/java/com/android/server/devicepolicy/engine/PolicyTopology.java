/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.devicepolicy.engine;

import static com.android.server.devicepolicy.engine.PolicyPropagationRule.DEVICE_TO_USER;
import static com.android.server.devicepolicy.engine.PolicyPropagationRule.INHERITABLE_PROFILE;
import static com.android.server.devicepolicy.engine.PolicyPropagationRule.SELF;
import static com.android.server.devicepolicy.engine.PolicyPropagationRule.SESSION_ACTIVE;

import android.annotation.NonNull;

import com.android.server.utils.Slogf;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The policy topology contains the information necessary to determine which resources are affected
 * by a policy set at a given scope, and which scopes must be considered when resolving a policy for
 * a given resource. The topology depends on the current state of the system (e.g., which users are
 * running) and is updated in response to system events (e.g., when a user is started).
 */
public class PolicyTopology implements ReadOnlyTopology {
    private static final String TAG = Tag.of(PolicyTopology.class);

    /**
     * A policy propagation path.
     *
     * @param scope The source scope of the edge.
     * @param resource The target resource of the edge.
     * @param rule The propagation rule.
     */
    public record Path(
            @NonNull Scope scope,
            @NonNull PolicyPropagationRule rule,
            @NonNull Resource resource) {}

    private final BipartiteGraph<Scope, Resource, PolicyPropagationRule> mGraph =
            new BipartiteGraph<>();

    public PolicyTopology() {
        addScope(Scope.device());
        addResource(Resource.deviceWide());
        Scope scope = Scope.device();
        Resource resource = Resource.deviceWide();
        Slogf.d(
                TAG,
                "addPath(%s, %s, %s)",
                scope,
                PolicyPropagationRule.DEVICE_TO_DEVICE,
                resource);
        mGraph.addEdge(scope, PolicyPropagationRule.DEVICE_TO_DEVICE, resource);
    }

    /**
     * Updates the topology based on a system event and returns all paths that were added or removed
     * as a result of the event.
     *
     * @param event The system event that occurred.
     * @return A set of paths that were added or removed.
     */
    @NonNull
    public Set<Path> processEvent(@NonNull Event event) {
        Slogf.i(TAG, "processEvent(%s)", event);
        var dirtyPaths = new HashSet<Path>();

        switch (event) {
            case Event.UserCreated(int userId) -> {
                Scope userScope = Scope.user(userId);
                Resource userRes = Resource.perUser(userId);
                if (checkNodesAbsent(userScope, userRes)) {
                    addScope(userScope);
                    addResource(userRes);
                    addPath(userScope, userRes, SELF, dirtyPaths);
                    addPath(Scope.device(), userRes, DEVICE_TO_USER, dirtyPaths);
                }
            }
            case Event.InheritableProfile(int userId, int parentUserId) -> {
                Scope parentScope = Scope.user(parentUserId);
                Resource userRes = Resource.perUser(userId);
                if (checkNodesPresent(parentScope, userRes)) {
                    addPath(parentScope, userRes, INHERITABLE_PROFILE, dirtyPaths);
                }
            }
            case Event.UserStarted(int userId) -> {
                Scope userScope = Scope.user(userId);
                Resource deviceRes = Resource.deviceWide();
                if (checkNodesPresent(userScope, deviceRes)) {
                    addPath(userScope, deviceRes, SESSION_ACTIVE, dirtyPaths);
                }
            }
            case Event.UserStopped(int userId) -> {
                Scope userScope = Scope.user(userId);
                Resource deviceRes = Resource.deviceWide();
                if (checkNodesPresent(userScope, deviceRes)) {
                    removePath(userScope, deviceRes, SESSION_ACTIVE, dirtyPaths);
                }
            }
            case Event.UserRemoved(int userId) -> {
                Scope userScope = Scope.user(userId);
                Resource userRes = Resource.perUser(userId);
                if (checkNodesPresent(userScope, userRes)) {
                    dirtyPaths.addAll(removeScope(userScope));
                    dirtyPaths.addAll(removeResource(userRes));
                }
            }
        }

        return dirtyPaths;
    }

    private boolean checkNodesPresent(@NonNull Scope scope, @NonNull Resource resource) {
        boolean valid = true;
        if (!containsScope(scope)) {
            Slogf.wtf(TAG, "scope missing %s", scope);
            valid = false;
        }
        if (!containsResource(resource)) {
            Slogf.wtf(TAG, "resource missing %s", resource);
            valid = false;
        }
        return valid;
    }

    private boolean checkNodesAbsent(@NonNull Scope scope, @NonNull Resource resource) {
        boolean valid = true;
        if (containsScope(scope)) {
            Slogf.wtf(TAG, "scope already exists %s", scope);
            valid = false;
        }
        if (containsResource(resource)) {
            Slogf.wtf(TAG, "resource already exists %s", resource);
            valid = false;
        }
        return valid;
    }

    private void addPath(
            @NonNull Scope scope,
            @NonNull Resource res,
            @NonNull PolicyPropagationRule rule,
            @NonNull Set<Path> dirtyPaths) {
        Slogf.d(TAG, "addPath(%s, %s, %s)", scope, rule, res);
        if (mGraph.addEdge(scope, rule, res)) {
            dirtyPaths.add(new Path(scope, rule, res));
        } else {
            Slogf.wtf(TAG, "addPath: edge already exists %s -> %s -> %s", scope, rule, res);
        }
    }

    private void removePath(
            @NonNull Scope scope,
            @NonNull Resource res,
            @NonNull PolicyPropagationRule rule,
            @NonNull Set<Path> dirtyPaths) {
        Slogf.d(TAG, "removePath(%s, %s, %s)", scope, rule, res);
        if (mGraph.removeEdge(scope, rule, res)) {
            dirtyPaths.add(new Path(scope, rule, res));
        } else {
            Slogf.wtf(TAG, "removePath: edge does not exist %s -> %s -> %s", scope, rule, res);
        }
    }

    private void addScope(@NonNull Scope scope) {
        Slogf.d(TAG, "addScope(%s)", scope);
        mGraph.addLeftNode(scope);
    }

    @NonNull
    private List<Path> removeScope(@NonNull Scope scope) {
        Slogf.d(TAG, "removeScope(%s)", scope);
        var result = new ArrayList<Path>();
        if (!containsScope(scope)) {
            return result;
        }
        for (PolicyPropagationRule rule : mGraph.getLeftEdgeValues(scope)) {
            for (Resource resource : mGraph.getRightNodes(scope, rule)) {
                result.add(new Path(scope, rule, resource));
            }
        }
        mGraph.removeLeftNode(scope);
        return result;
    }

    private void addResource(@NonNull Resource resource) {
        Slogf.d(TAG, "addResource(%s)", resource);
        mGraph.addRightNode(resource);
    }

    @NonNull
    private List<Path> removeResource(@NonNull Resource resource) {
        Slogf.d(TAG, "removeResource(%s)", resource);
        var result = new ArrayList<Path>();
        if (!containsResource(resource)) {
            return result;
        }
        for (PolicyPropagationRule rule : mGraph.getRightEdgeValues(resource)) {
            for (Scope scope : mGraph.getLeftNodes(resource, rule)) {
                result.add(new Path(scope, rule, resource));
            }
        }
        mGraph.removeRightNode(resource);
        return result;
    }

    /**
     * Returns all scopes that affect a resource via the specified propagation rules.
     *
     * <p>The order in the resulting list follows the iteration order of {@code rules}.
     *
     * @param resource The resource to query.
     * @param rules The collection of propagation rules to consider.
     * @return A list of scopes affecting the resource.
     * @throws IllegalArgumentException if the resource is not in the topology.
     */
    @Override
    @NonNull
    public List<Scope> getAffectingScopes(
            @NonNull Resource resource, @NonNull Collection<PolicyPropagationRule> rules) {
        if (!containsResource(resource)) {
            throw new IllegalArgumentException("Resource does not exist: " + resource);
        }
        var result = new ArrayList<Scope>();
        for (var rule : rules) {
            result.addAll(mGraph.getLeftNodes(resource, rule));
        }
        return result;
    }

    /**
     * Returns all resources affected by a scope via the specified propagation rules.
     *
     * <p>The order in the resulting list follows the iteration order of {@code rules}.
     *
     * @param scope The scope to query.
     * @param rules The collection of propagation rules to consider.
     * @return A list of resources affected by the scope.
     * @throws IllegalArgumentException if the scope is not in the topology.
     */
    @Override
    @NonNull
    public List<Resource> getAffectedResources(
            @NonNull Scope scope, @NonNull Collection<PolicyPropagationRule> rules) {
        if (!containsScope(scope)) {
            throw new IllegalArgumentException("Scope does not exist: " + scope);
        }
        var result = new ArrayList<Resource>();
        for (var rule : rules) {
            result.addAll(mGraph.getRightNodes(scope, rule));
        }
        return result;
    }

    /** Returns all scopes present in the topology. */
    @Override
    @NonNull
    public Set<Scope> getScopes() {
        return mGraph.getLeftNodes();
    }

    /**
     * Checks if the topology contains the specified scope.
     *
     * @param scope The scope to check.
     * @return {@code true} if the topology contains the scope, {@code false} otherwise.
     */
    @Override
    public boolean containsScope(@NonNull Scope scope) {
        return mGraph.containsLeftNode(scope);
    }

    /**
     * Checks if the topology contains the specified resource.
     *
     * @param resource The resource to check.
     * @return {@code true} if the topology contains the resource, {@code false} otherwise.
     */
    @Override
    public boolean containsResource(@NonNull Resource resource) {
        return mGraph.containsRightNode(resource);
    }
}
