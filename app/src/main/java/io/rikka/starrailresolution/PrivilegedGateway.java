package io.rikka.starrailresolution;

import org.json.JSONObject;

/** The UI depends on operations, independently of how their privilege was granted. */
interface PrivilegedGateway {
    static boolean isUserAction(String action) {
        return java.util.Arrays.asList("status","apply","official","undo","fps-on","fps-off").contains(action);
    }
    JSONObject execute(String action,Integer width) throws Exception;
}
