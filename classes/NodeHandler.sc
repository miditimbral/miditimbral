/*
Represents a Synth Node on the server.
*/
NodeHandler {

	/* Constructor parameters */
	var patch, outBus, verbose;

	var node;

	// Constructor. Note that the SuperCollider uses channel numbers 0-15 while most other MIDI devices use channel numbers 1-16.
	*new { |patch, outBus = 0, verbose = false|
		^super.newCopyArgs(patch, outBus, verbose).init()
	}

	init {
		node = Synth(defName: patch.symbolOnServer, args: [\out, outBus]);

		/*
		// Bundle the synth node to delay start according to fixed server latency
		notes[channel][note] = Server.default.bind {
		Synth(defName: patchFn, args: [\out, outBus]);
		};
		*/

		// Set NamedControls
		// ...

		NodeWatcher.register(node); // Allows us to call .isPlaying on a running Synth Node

		if (verbose == true) {
			("[NodeHandler] init " ++ node ++ " outBus: " ++ outBus).postln;
		};
	}

	// ----------------------------------------------------------------
	/* Methods for directly interacting with Synth Nodes */

	free {
		node.free
		/*
		if (node.isPlaying, {
			node.free;

			if (verbose == true) {
				("[NodeHandler] freeNode: " ++ node).postln;
			};
		}, {
			if (verbose == true) {
				("[NodeHandler] freeNode: " ++ node ++ " not playing!").postln;
			};
		})
		*/
	}

	/*
	freeAll { |verbose = false|
		Server.default.freeAll; // Or Server.freeAll?

		if (verbose == true) {
			("[NodeHandler] globalPanic").postln;
		}
	}
	*/

	isPlaying {
		^node.isPlaying
	}

	setControl { |symbol, value|
		//if (this.isPlaying) {
			node.set(symbol, value);

			if (verbose == true) {
				("[NodeHandler] setControl " ++ node ++ " symbol: \\" ++ symbol ++ "=" ++ value).postln;
			}
		//}
	}
	// ----------------------------------------------------------------



	// ----------------------------------------------------------------
	/* Conveneince methods that can be called to improve readability */

	openGate {
		this.setControl(\gate, 1)
	}

	closeGate {
		this.setControl(\gate, 0)
	}

	setTempo { |tempo|
		this.setControl(\tempo, tempo) // This seems to round in the synths for some reason. Can we set the precision?
	}

	setKey { |key|
		this.setControl(\key, key)
	}

	setVelocity { |velocity|
		this.setControl(\velocity, velocity)
	}

	setTouch { |value|
		this.setControl(\touch, value)
	}

	setCC { |ccNum, value|
		this.setControl(("cc" ++ ccNum.asString).asSymbol, value)
	}

	setNrpn { |nrpnNum, value|
		this.setControl(("nrpn" ++ nrpnNum.asString).asSymbol, value)
	}
	// ----------------------------------------------------------------
}