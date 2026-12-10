package Plugins::LyrAMP::Plugin;

# This file is part of Lyrion-android (LyrAMP), a native Android client and player for Lyrion
# Music Server.
#
# This program is free software: you can redistribute it and/or modify it under the terms of the
# GNU General Public License as published by the Free Software Foundation, either version 3 of the
# License, or (at your option) any later version. See the LICENSE file for details.
#
# LMS counts a play when it opens a track's stream (Slim::Player::Song). Tracks the phone played
# from its own downloads, without the server, never get there. This adds one command so the app
# can record them afterwards:
#
#   lyramp played <track id> <unix time>
#
# It adds one to the track's play count and moves its last played time to <unix time> when that is
# later, the same fields LMS itself updates. Answers with the new count, or an error for an
# unknown track. "lyramp version ?" tells the app the plugin is there.

use strict;
use base qw(Slim::Plugin::Base);

use Scalar::Util qw(blessed);
use Slim::Control::Request;
use Slim::Utils::Log;

my $log = Slim::Utils::Log->addLogCategory({
	category     => 'plugin.lyramp',
	defaultLevel => 'WARN',
	description  => 'PLUGIN_LYRAMP',
});

use constant VERSION => '1.0.0';

sub initPlugin {
	my $class = shift;
	$class->SUPER::initPlugin(@_);

	#                                                            needs client, is query, has tags
	Slim::Control::Request::addDispatch(['lyramp', 'version', '?'],              [0, 1, 0, \&versionQuery]);
	Slim::Control::Request::addDispatch(['lyramp', 'played', '_track', '_time'], [0, 0, 0, \&playedCommand]);
}

sub versionQuery {
	my $request = shift;
	$request->addResult('_version', VERSION);
	$request->setStatusDone();
}

sub playedCommand {
	my $request = shift;

	my $id   = $request->getParam('_track');
	my $time = $request->getParam('_time');

	if ( !defined $id || $id !~ /^\d+$/ || !defined $time || $time !~ /^\d+$/ ) {
		$request->setStatusBadParams();
		return;
	}

	# The scanner holds the persistent tables while it runs, as Song.pm also checks.
	if ( Slim::Music::Import->stillScanning() ) {
		$request->addResult('error', 'scanning');
		$request->setStatusDone();
		return;
	}

	my $track = Slim::Schema->rs('Track')->find($id);
	my $persistent = blessed($track) && $track->can('retrievePersistent') ? $track->retrievePersistent : undef;

	if ( !$persistent ) {
		main::INFOLOG && $log->is_info && $log->info("No local track $id");
		$request->addResult('error', 'unknown track');
		$request->setStatusDone();
		return;
	}

	# Never in the future, and never earlier than a play LMS already has.
	my $now = time();
	$time = $now if $time > $now;
	my $count = ( $persistent->playcount || 0 ) + 1;
	$persistent->set( playcount => $count );
	$persistent->set( lastplayed => $time ) if !$persistent->lastplayed || $persistent->lastplayed < $time;
	$persistent->update;

	main::INFOLOG && $log->is_info && $log->info("Track $id played offline at $time; play count now $count");

	$request->addResult('count', $count);
	$request->setStatusDone();
}

1;
