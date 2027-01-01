package com.quotexauto.omega

import android.content.Context
import java.util.Locale

/** Durable per-pair AUTO owner state. Manual strategy selection remains unaffected. */
object AtlasStrategyOwnerPersistence {
    private const val PREFS = "q_atlas_owner_persistence_v1"

    @Synchronized
    internal fun read(context: Context, pair: String): StrategyOwnerState? {
        val key=key(pair); if(key.isBlank()) return null
        val prefs=context.applicationContext.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
        val prefix="pair_"+key
        if(!prefs.contains(prefix+"_regime")) return null
        val stored=prefs.getString(prefix+"_owner",null)
        val valid=stored?.takeIf { AtlasStrategyCatalogue.find(it)!=null }
        if(stored!=null && valid==null) { clear(context,pair); return null }
        return StrategyOwnerState(
            strategyId=valid,
            committedRegime=prefs.getString(prefix+"_regime","") ?: "",
            pendingRegime=prefs.getString(prefix+"_pending",null),
            pendingIntervals=prefs.getInt(prefix+"_pending_count",0).coerceAtLeast(0),
            mayChooseNewOwner=valid==null,
            lastObservedInterval=prefs.getLong(prefix+"_last_interval",Long.MIN_VALUE)
        )
    }

    /** Persist only changed state synchronously; avoids disk writes on every captured frame. */
    @Synchronized
    internal fun write(context: Context,pair:String,state:StrategyOwnerState) {
        val key=key(pair); if(key.isBlank()) return
        val prefs=context.applicationContext.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
        val prefix="pair_"+key
        val unchanged=prefs.getString(prefix+"_owner",null)==state.strategyId &&
            prefs.getString(prefix+"_regime","")==state.committedRegime &&
            prefs.getString(prefix+"_pending",null)==state.pendingRegime &&
            prefs.getInt(prefix+"_pending_count",0)==state.pendingIntervals &&
            prefs.getLong(prefix+"_last_interval",Long.MIN_VALUE)==state.lastObservedInterval
        if(unchanged) return
        prefs.edit().putString(prefix+"_owner",state.strategyId)
            .putString(prefix+"_regime",state.committedRegime)
            .putString(prefix+"_pending",state.pendingRegime)
            .putInt(prefix+"_pending_count",state.pendingIntervals)
            .putLong(prefix+"_last_interval",state.lastObservedInterval).commit()
    }

    @Synchronized
    internal fun clear(context:Context,pair:String) {
        val key=key(pair); if(key.isBlank()) return
        val prefix="pair_"+key
        context.applicationContext.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit()
            .remove(prefix+"_owner").remove(prefix+"_regime").remove(prefix+"_pending")
            .remove(prefix+"_pending_count").remove(prefix+"_last_interval").commit()
    }

    private fun key(pair:String):String {
        val clean=pair.trim().uppercase(Locale.ROOT)
        if(clean.isBlank() || clean=="غير محدد") return ""
        return clean.replace(Regex("[^A-Z0-9]+"),"_").trim('_').take(32)
    }
}
