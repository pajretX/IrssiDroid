use strict;
use warnings;
use utf8;
use Irssi;
use IO::Socket::UNIX;
use IO::Select;
use JSON::PP;
use Encode qw(decode encode);
use Time::HiRes qw(time);

our $VERSION = '1.2.0';
our %IRSSI = (
    authors     => 'Antigravity',
    name        => 'irssi_bridge',
    description => 'Unix socket JSON bridge connecting irssi to IrssiDroid Android app',
    license     => 'MIT',
);

my $SOCKET_PATH = $ENV{IRSSI_BRIDGE_SOCK} || '/run/irssi-bridge/irssi.sock';
my $sock;
my $sel;
my $in_buf = '';
my $json = JSON::PP->new->utf8(1)->canonical(1);
my $io_tag;
my $reconnect_tag;
my %pending_whois;
my %pending_mode_list;
my %otr_state; # key: lc("$network|$nick") => 'off' | 'unverified' | 'encrypted'

sub now_ms {
    return int(time() * 1000);
}

sub safe_utf8 {
    my ($s) = @_;
    return '' unless defined $s;
    # Strip IRC formatting codes and CTCP \x01 delimiters
    $s =~ s/\x03(?:\d{1,2}(?:,\d{1,2})?)?//g;
    $s =~ s/[\x01\x02\x0f\x16\x1d\x1f\x1e]//g;
    if (!utf8::is_utf8($s)) {
        eval { $s = decode('UTF-8', $s, Encode::FB_CROAK) };
        if ($@) {
            $s = decode('ISO-8859-2', $s);
        }
    }
    return $s;
}

sub send_event {
    my ($payload) = @_;
    return unless $sock;
    my $line;
    eval { $line = $json->encode($payload) . "\n"; };
    return if $@;
    my $written = eval { syswrite($sock, $line) };
    if (!defined $written) {
        disconnect_socket('write error');
    }
}

sub is_highlight {
    my ($server, $text) = @_;
    return 0 unless $server && defined $text;
    my $nick = $server->{nick} || '';
    return 0 unless length $nick;
    my $qnick = quotemeta($nick);
    return ($text =~ /(?<![A-Za-z0-9_\[\]\\`^\{\|\}-])$qnick(?![A-Za-z0-9_\[\]\\`^\{\|\}-])/i) ? 1 : 0;
}

sub get_ignores_list {
    my @list;
    for my $ig (Irssi::ignores()) {
        push @list, safe_utf8($ig->{mask} || '');
    }
    return \@list;
}

sub is_nick_ignored {
    my ($nick) = @_;
    return 0 unless defined $nick && length $nick;
    my $ln = lc($nick);
    for my $ig (Irssi::ignores()) {
        my $mask = lc($ig->{mask} || '');
        if ($mask eq $ln || $mask eq "$ln!*@*" || $mask =~ /^\Q$ln\E!/ ) {
            return 1;
        }
    }
    return 0;
}

sub build_sync_payload {
    my @servers;
    my @channels;
    my @queries;

    for my $s (Irssi::servers()) {
        push @servers, {
            tag       => safe_utf8($s->{tag}),
            address   => safe_utf8($s->{address}),
            nick      => safe_utf8($s->{nick}),
            connected => $s->{connected} ? JSON::PP::true : JSON::PP::false,
        };
    }

    for my $c (Irssi::channels()) {
        my $tag = $c->{server} ? safe_utf8($c->{server}{tag}) : '';
        my $nick = $c->{server} ? safe_utf8($c->{server}{nick}) : '';
        push @channels, {
            network  => $tag,
            target   => safe_utf8($c->{name}),
            topic    => safe_utf8($c->{topic}),
            mode     => safe_utf8($c->{mode}),
            own_nick => $nick,
            is_pm    => JSON::PP::false,
            ignored  => JSON::PP::false,
        };
    }

    for my $q (Irssi::queries()) {
        my $tag = $q->{server} ? safe_utf8($q->{server}{tag}) : '';
        my $nick = $q->{server} ? safe_utf8($q->{server}{nick}) : '';
        my $qname = safe_utf8($q->{name});
        push @queries, {
            network  => $tag,
            target   => $qname,
            topic    => '',
            mode     => '',
            own_nick => $nick,
            is_pm    => JSON::PP::true,
            ignored  => is_nick_ignored($qname) ? JSON::PP::true : JSON::PP::false,
        };
    }

    return {
        type     => 'sync',
        servers  => \@servers,
        channels => \@channels,
        queries  => \@queries,
        ignores  => get_ignores_list(),
        ts       => now_ms(),
    };
}

sub build_names_payload {
    my ($network, $target) = @_;
    my $chan = find_channel($network, $target);
    return {
        type    => 'names',
        network => $network,
        target  => $target,
        own_op  => JSON::PP::false,
        own_hop => JSON::PP::false,
        nicks   => [],
    } unless $chan;

    my $own_nick = $chan->{server} ? lc($chan->{server}{nick} || '') : '';
    my $own_op = 0;
    my $own_hop = 0;

    my @nicks;
    for my $n ($chan->nicks()) {
        my $prefix = '';
        if ($n->{op}) {
            $prefix = '@';
        } elsif ($n->{halfop}) {
            $prefix = '%';
        } elsif ($n->{voice}) {
            $prefix = '+';
        }
        if (lc($n->{nick} || '') eq $own_nick) {
            $own_op = 1 if $n->{op};
            $own_hop = 1 if $n->{halfop};
        }
        push @nicks, {
            nick    => safe_utf8($n->{nick}),
            host    => safe_utf8($n->{host} || ''),
            prefix  => $prefix,
            op      => $n->{op} ? JSON::PP::true : JSON::PP::false,
            halfop  => $n->{halfop} ? JSON::PP::true : JSON::PP::false,
            voice   => $n->{voice} ? JSON::PP::true : JSON::PP::false,
            ignored => is_nick_ignored($n->{nick}) ? JSON::PP::true : JSON::PP::false,
        };
    }

    return {
        type    => 'names',
        network => $chan->{server} ? safe_utf8($chan->{server}{tag}) : $network,
        target  => safe_utf8($chan->{name}),
        own_op  => $own_op ? JSON::PP::true : JSON::PP::false,
        own_hop => $own_hop ? JSON::PP::true : JSON::PP::false,
        nicks   => \@nicks,
    };
}

sub build_channel_info_payload {
    my ($network, $target) = @_;
    my $chan = find_channel($network, $target);
    return {
        type    => 'channel_info',
        network => $network,
        target  => $target,
        topic   => '',
        mode    => '',
        key     => '',
        limit   => 0,
        bans    => [],
        excepts => [],
        invex   => [],
    } unless $chan;

    my @bans;
    for my $b ($chan->bans()) {
        push @bans, safe_utf8($b->{ban} || '');
    }

    return {
        type    => 'channel_info',
        network => $chan->{server} ? safe_utf8($chan->{server}{tag}) : $network,
        target  => safe_utf8($chan->{name}),
        topic   => safe_utf8($chan->{topic} || ''),
        mode    => safe_utf8($chan->{mode} || ''),
        key     => safe_utf8($chan->{key} || ''),
        limit   => int($chan->{limit} || 0),
        bans    => \@bans,
        excepts => [],
        invex   => [],
    };
}

sub find_server {
    my ($network) = @_;
    if (defined $network && length $network) {
        for my $s (Irssi::servers()) {
            return $s if lc($s->{tag}) eq lc($network);
        }
    }
    my ($first) = Irssi::servers();
    return $first;
}

sub find_channel {
    my ($network, $target) = @_;
    for my $c (Irssi::channels()) {
        my $tag = $c->{server} ? $c->{server}{tag} : '';
        if ((!defined $network || !length $network || lc($tag) eq lc($network))
            && lc($c->{name}) eq lc($target)) {
            return $c;
        }
    }
    return undef;
}

sub find_window_item {
    my ($network, $target) = @_;
    my $s = find_server($network);
    return undef unless $s && defined $target && length $target;
    my $item = $s->window_item_find($target);
    return $item if $item;
    return find_channel($network, $target);
}

sub handle_command {
    my ($cmd_obj) = @_;
    my $cmd = $cmd_obj->{cmd} || '';

    if ($cmd eq 'get_sync') {
        send_event(build_sync_payload());
        return;
    }

    if ($cmd eq 'get_names') {
        send_event(build_names_payload($cmd_obj->{network} || '', $cmd_obj->{target} || ''));
        return;
    }

    if ($cmd eq 'get_channel_info') {
        my $net = $cmd_obj->{network} || '';
        my $tgt = $cmd_obj->{target} || '';
        send_event(build_channel_info_payload($net, $tgt));
        my $server = find_server($net);
        if ($server && length $tgt) {
            my $lk = lc($tgt);
            $pending_mode_list{"$lk:e"} = [];
            $pending_mode_list{"$lk:I"} = [];
            $server->send_raw("MODE $tgt +e");
            $server->send_raw("MODE $tgt +I");
        }
        return;
    }

    if ($cmd eq 'set_mode') {
        my $server = find_server($cmd_obj->{network} || '');
        my $target = $cmd_obj->{target} || '';
        my $mode   = $cmd_obj->{mode} || '';
        return unless $server && length $target && length $mode;
        my $enc_target = encode('UTF-8', $target);
        my $enc_mode   = encode('UTF-8', $mode);
        $server->command("MODE $enc_target $enc_mode");
        Irssi::timeout_add_once(400, sub {
            send_event(build_channel_info_payload($cmd_obj->{network} || '', $target));
            send_event(build_names_payload($cmd_obj->{network} || '', $target));
        }, undef);
        return;
    }

    if ($cmd eq 'set_topic') {
        my $server = find_server($cmd_obj->{network} || '');
        my $target = $cmd_obj->{target} || '';
        my $topic  = defined $cmd_obj->{topic} ? $cmd_obj->{topic} : '';
        return unless $server && length $target;
        my $enc_target = encode('UTF-8', $target);
        my $enc_topic  = encode('UTF-8', $topic);
        $server->command("TOPIC $enc_target $enc_topic");
        return;
    }

    if ($cmd eq 'kick') {
        my $server = find_server($cmd_obj->{network} || '');
        my $target = $cmd_obj->{target} || '';
        my $nick   = $cmd_obj->{nick} || '';
        my $reason = $cmd_obj->{reason} || '';
        return unless $server && length $target && length $nick;
        my $enc_t = encode('UTF-8', $target);
        my $enc_n = encode('UTF-8', $nick);
        my $enc_r = encode('UTF-8', $reason);
        $server->command(length($enc_r) ? "KICK $enc_t $enc_n $enc_r" : "KICK $enc_t $enc_n");
        return;
    }

    if ($cmd eq 'ban') {
        my $server = find_server($cmd_obj->{network} || '');
        my $target = $cmd_obj->{target} || '';
        my $mask   = $cmd_obj->{mask} || '';
        my $kick_nick = $cmd_obj->{kick_nick} || '';
        my $reason = $cmd_obj->{reason} || '';
        return unless $server && length $target && length $mask;
        my $enc_t = encode('UTF-8', $target);
        my $enc_m = encode('UTF-8', $mask);
        $server->command("MODE $enc_t +b $enc_m");
        if (length $kick_nick) {
            my $enc_n = encode('UTF-8', $kick_nick);
            my $enc_r = encode('UTF-8', $reason);
            $server->command(length($enc_r) ? "KICK $enc_t $enc_n $enc_r" : "KICK $enc_t $enc_n");
        }
        return;
    }

    if ($cmd eq 'ignore') {
        my $nick = $cmd_obj->{nick} || '';
        return unless length $nick;
        my $mask = $cmd_obj->{mask} || "$nick!*@*";
        Irssi::command("IGNORE $mask ALL");
        send_event(build_sync_payload());
        return;
    }

    if ($cmd eq 'unignore') {
        my $nick = $cmd_obj->{nick} || '';
        return unless length $nick;
        my $ln = lc($nick);
        for my $ig (Irssi::ignores()) {
            my $m = $ig->{mask} || '';
            if (lc($m) eq $ln || lc($m) eq "$ln!*@*" || lc($m) =~ /^\Q$ln\E!/) {
                Irssi::command("UNIGNORE $m");
            }
        }
        send_event(build_sync_payload());
        return;
    }

    if ($cmd eq 'whois') {
        my $server = find_server($cmd_obj->{network} || '');
        my $nick   = $cmd_obj->{nick} || '';
        return unless $server && length $nick;
        $pending_whois{lc($nick)} = {
            nick     => $nick,
            network  => safe_utf8($server->{tag}),
            userhost => '',
            realname => '',
            server   => '',
            channels => '',
            idle     => '',
            signon   => '',
            account  => '',
            away     => '',
            ircop    => '',
            secure   => '',
            actual   => '',
            modes    => '',
        };
        $server->send_raw("WHOIS $nick");
        return;
    }

    if ($cmd eq 'dcc_send') {
        my $server = find_server($cmd_obj->{network} || '');
        my $nick   = $cmd_obj->{nick} || '';
        my $path   = $cmd_obj->{path} || '';
        return unless $server && length $nick && length $path && -f $path;
        my $enc_n = encode('UTF-8', $nick);
        my $enc_p = encode('UTF-8', $path);
        $server->command("DCC SEND $enc_n $enc_p");
        return;
    }

    if ($cmd eq 'dcc_accept') {
        my $server = find_server($cmd_obj->{network} || '');
        my $nick   = $cmd_obj->{nick} || '';
        my $file   = $cmd_obj->{file} || '';
        my $dest   = $cmd_obj->{dest_dir} || '/opt/irssi-bridge/dcc_tmp/received';
        return unless $server && length $nick && length $file;
        Irssi::command("SET dcc_download_path $dest") if length $dest;
        my $enc_n = encode('UTF-8', $nick);
        my $enc_f = encode('UTF-8', $file);
        $server->command("DCC GET $enc_n $enc_f");
        return;
    }

    if ($cmd eq 'dcc_reject') {
        my $server = find_server($cmd_obj->{network} || '');
        my $nick   = $cmd_obj->{nick} || '';
        my $file   = $cmd_obj->{file} || '';
        return unless $server && length $nick;
        my $enc_n = encode('UTF-8', $nick);
        my $enc_f = encode('UTF-8', $file);
        $server->command(length($enc_f) ? "DCC CLOSE GET $enc_n $enc_f" : "DCC CLOSE GET $enc_n");
        return;
    }

    if ($cmd eq 'reload_autoop') {
        Irssi::command('autoop_load');
        return;
    }

    if ($cmd eq 'list_scripts') {
        my @loaded;
        no strict 'refs';
        for my $sym (sort keys %{'Irssi::Script::'}) {
            next unless $sym =~ /::$/;
            (my $name = $sym) =~ s/::$//;
            push @loaded, $name;
        }
        use strict 'refs';
        send_event({
            type   => 'scripts_loaded',
            loaded => \@loaded,
        });
        return;
    }

    if ($cmd eq 'script_action') {
        my $name   = $cmd_obj->{name} || '';
        my $action = $cmd_obj->{action} || 'load';
        return unless length $name;
        if ($action eq 'unload') {
            return if $name =~ /^irssi_bridge(\.pl)?$/;
            (my $mod = $name) =~ s/\.pl$//;
            Irssi::command("SCRIPT UNLOAD $mod");
        } elsif ($name =~ /^irssi_bridge(\.pl)?$/ && $action eq 'reload') {
            # Reload self safely outside the socket callback and without calling old package subs
            Irssi::timeout_add_once(50, sub {
                Irssi::command("SCRIPT LOAD $name");
            }, undef);
            return;
        } else {
            Irssi::command("SCRIPT LOAD $name");
        }
        Irssi::timeout_add_once(300, sub {
            eval { handle_command({ cmd => 'list_scripts' }) };
        }, undef);
        return;
    }

    if ($cmd eq 'ctcp') {
        my $server  = find_server($cmd_obj->{network} || '');
        my $nick    = $cmd_obj->{nick} || '';
        my $command = uc($cmd_obj->{command} || 'PING');
        my $text    = defined $cmd_obj->{text} ? $cmd_obj->{text} : '';
        return unless $server && length $nick && length $command;
        my $payload = length($text) ? "$command $text" : $command;
        $server->command("CTCP $nick $payload");
        return;
    }

    if ($cmd eq 'otr_action') {
        my $server = find_server($cmd_obj->{network} || '');
        my $nick   = $cmd_obj->{nick} || '';
        my $action = lc($cmd_obj->{action} || 'start');
        my $secret = defined $cmd_obj->{secret} ? $cmd_obj->{secret} : '';
        my $item   = ($server && length $nick) ? find_window_item($server->{tag}, $nick) : undef;
        my $target = $item || $server;
        return unless $target;

        if ($action eq 'start') {
            $target->command("OTR START");
        } elsif ($action eq 'finish') {
            $target->command("OTR FINISH");
            if ($server && length $nick) {
                my $key = lc($server->{tag} . '|' . $nick);
                $otr_state{$key} = 'off';
                send_event({
                    type    => 'otr_status',
                    network => safe_utf8($server->{tag}),
                    target  => safe_utf8($nick),
                    state   => 'off',
                });
            }
        } elsif ($action eq 'auth' && length $secret) {
            $target->command("OTR AUTH $secret");
        } elsif ($action eq 'trust') {
            $target->command("OTR TRUST");
            if ($server && length $nick) {
                my $key = lc($server->{tag} . '|' . $nick);
                $otr_state{$key} = 'encrypted';
                send_event({
                    type    => 'otr_status',
                    network => safe_utf8($server->{tag}),
                    target  => safe_utf8($nick),
                    state   => 'encrypted',
                });
            }
        } elsif ($action eq 'distrust') {
            $target->command("OTR DISTRUST");
            if ($server && length $nick) {
                my $key = lc($server->{tag} . '|' . $nick);
                $otr_state{$key} = 'unverified';
                send_event({
                    type    => 'otr_status',
                    network => safe_utf8($server->{tag}),
                    target  => safe_utf8($nick),
                    state   => 'unverified',
                });
            }
        } elsif ($action eq 'contexts') {
            $target->command("OTR CONTEXTS");
        }
        return;
    }

    if ($cmd eq 'send_msg') {
        my $network = $cmd_obj->{network} || '';
        my $target  = $cmd_obj->{target} || '';
        my $text    = $cmd_obj->{text};
        return unless defined $text && length $text;

        my $server = find_server($network);
        return unless $server;
        my $item = find_window_item($network, $target);

        if ($text =~ m{^/me\s+(.+)$}i) {
            my $action = $1;
            $server->command("ACTION $target $action");
            return;
        }

        if ($text =~ m{^/}) {
            if ($item) {
                $item->command($text);
            } else {
                $server->command($text);
            }
            return;
        }

        if ($target) {
            my $enc_target = encode('UTF-8', $target);
            my $enc_text   = encode('UTF-8', $text);
            $server->command("MSG $enc_target $enc_text");
        }
        return;
    }

    if ($cmd eq 'join') {
        my $server  = find_server($cmd_obj->{network} || '');
        my $channel = $cmd_obj->{channel} || '';
        return unless $server && length $channel;
        $server->command("JOIN $channel");
        return;
    }

    if ($cmd eq 'part') {
        my $server  = find_server($cmd_obj->{network} || '');
        my $channel = $cmd_obj->{channel} || '';
        return unless $server && length $channel;
        $server->command("PART $channel");
        return;
    }

    if ($cmd eq 'query') {
        my $server = find_server($cmd_obj->{network} || '');
        my $nick   = $cmd_obj->{nick} || '';
        return unless $server && length $nick;
        $server->command("QUERY $nick");
        send_event(build_sync_payload());
        return;
    }

    if ($cmd eq 'close_window') {
        my $item = find_window_item($cmd_obj->{network} || '', $cmd_obj->{target} || '');
        if ($item) {
            my $win = $item->window();
            $win->command('WINDOW CLOSE') if $win;
            send_event(build_sync_payload());
        }
        return;
    }
}

sub on_socket_readable {
    return unless $sock;
    my $chunk = '';
    my $n = sysread($sock, $chunk, 65536);
    if (!defined $n || $n == 0) {
        disconnect_socket('eof');
        return;
    }
    $in_buf .= $chunk;
    while ((my $idx = index($in_buf, "\n")) >= 0) {
        my $line = substr($in_buf, 0, $idx, '');
        substr($in_buf, 0, 1, '');
        next unless length $line;
        my $obj = eval { $json->decode($line) };
        if ($obj && ref($obj) eq 'HASH') {
            eval { handle_command($obj) };
        }
    }
}

sub disconnect_socket {
    my ($reason) = @_;
    if (defined $io_tag) {
        Irssi::input_remove($io_tag);
        undef $io_tag;
    }
    if ($sock) {
        close($sock);
        undef $sock;
    }
    undef $sel;
    $in_buf = '';
    schedule_reconnect();
}

sub connect_socket {
    return if $sock;
    return unless -S $SOCKET_PATH;
    my $s = IO::Socket::UNIX->new(
        Type => SOCK_STREAM,
        Peer => $SOCKET_PATH,
    );
    return unless $s;
    $s->blocking(0);
    $sock = $s;
    $in_buf = '';
    $io_tag = Irssi::input_add(fileno($sock), Irssi::INPUT_READ(), \&on_socket_readable, undef);
    if (defined $reconnect_tag) {
        Irssi::timeout_remove($reconnect_tag);
        undef $reconnect_tag;
    }
    send_event(build_sync_payload());
}

sub schedule_reconnect {
    return if defined $reconnect_tag;
    $reconnect_tag = Irssi::timeout_add(2000, sub {
        connect_socket();
        if ($sock && defined $reconnect_tag) {
            Irssi::timeout_remove($reconnect_tag);
            undef $reconnect_tag;
        }
    }, undef);
}

# --- WHOIS & MODE list reply hooks ---

Irssi::signal_add('event 311', sub {
    my ($server, $data) = @_;
    my (undef, $nick, $user, $host, undef, $real) = split(/\s+/, $data, 6);
    my $k = lc($nick || '');
    return unless exists $pending_whois{$k};
    $real =~ s/^:// if defined $real;
    $pending_whois{$k}{userhost} = safe_utf8("$user\@$host");
    $pending_whois{$k}{realname} = safe_utf8($real || '');
});

Irssi::signal_add('event 312', sub {
    my ($server, $data) = @_;
    my (undef, $nick, $srv, $info) = split(/\s+/, $data, 4);
    my $k = lc($nick || '');
    return unless exists $pending_whois{$k};
    $info =~ s/^:// if defined $info;
    $pending_whois{$k}{server} = safe_utf8($srv || '') . ($info ? ' (' . safe_utf8($info) . ')' : '');
});

Irssi::signal_add('event 319', sub {
    my ($server, $data) = @_;
    my (undef, $nick, $chans) = split(/\s+/, $data, 3);
    my $k = lc($nick || '');
    return unless exists $pending_whois{$k};
    $chans =~ s/^:// if defined $chans;
    $pending_whois{$k}{channels} .= ($pending_whois{$k}{channels} ? ' ' : '') . safe_utf8($chans || '');
});

Irssi::signal_add('event 317', sub {
    my ($server, $data) = @_;
    my (undef, $nick, $idle, $signon) = split(/\s+/, $data, 5);
    my $k = lc($nick || '');
    return unless exists $pending_whois{$k};
    my $sec = int($idle || 0);
    my $d = int($sec / 86400); $sec %= 86400;
    my $h = int($sec / 3600);  $sec %= 3600;
    my $m = int($sec / 60);    $sec %= 60;
    my @parts;
    push @parts, "${d}d" if $d;
    push @parts, "${h}h" if $h;
    push @parts, "${m}m" if $m;
    push @parts, "${sec}s" if $sec || !@parts;
    $pending_whois{$k}{idle} = join(' ', @parts);
    if (defined $signon && $signon =~ /^\d+$/) {
        my @lt = localtime($signon);
        $pending_whois{$k}{signon} = sprintf('%02d.%02d.%04d %02d:%02d', $lt[3], $lt[4]+1, $lt[5]+1900, $lt[2], $lt[1]);
    }
});

Irssi::signal_add('event 301', sub {
    my ($server, $data) = @_;
    my (undef, $nick, $reason) = split(/\s+/, $data, 3);
    my $k = lc($nick || '');
    return unless exists $pending_whois{$k};
    $reason =~ s/^:// if defined $reason;
    $pending_whois{$k}{away} = safe_utf8($reason || 'away');
});

Irssi::signal_add('event 313', sub {
    my ($server, $data) = @_;
    my (undef, $nick, $info) = split(/\s+/, $data, 3);
    my $k = lc($nick || '');
    return unless exists $pending_whois{$k};
    $info =~ s/^:// if defined $info;
    $pending_whois{$k}{ircop} = safe_utf8($info || 'IRC Operator');
});

Irssi::signal_add('event 671', sub {
    my ($server, $data) = @_;
    my (undef, $nick, $info) = split(/\s+/, $data, 3);
    my $k = lc($nick || '');
    return unless exists $pending_whois{$k};
    $info =~ s/^:// if defined $info;
    $pending_whois{$k}{secure} = safe_utf8($info || 'TLS/SSL');
});

Irssi::signal_add('event 338', sub {
    my ($server, $data) = @_;
    my (undef, $nick, $rest) = split(/\s+/, $data, 3);
    my $k = lc($nick || '');
    return unless exists $pending_whois{$k};
    $rest =~ s/^:// if defined $rest;
    $pending_whois{$k}{actual} = safe_utf8($rest || '');
});

Irssi::signal_add('event 378', sub {
    my ($server, $data) = @_;
    my (undef, $nick, $rest) = split(/\s+/, $data, 3);
    my $k = lc($nick || '');
    return unless exists $pending_whois{$k};
    $rest =~ s/^:// if defined $rest;
    $pending_whois{$k}{actual} = safe_utf8($rest || '');
});

Irssi::signal_add('event 379', sub {
    my ($server, $data) = @_;
    my (undef, $nick, $rest) = split(/\s+/, $data, 3);
    my $k = lc($nick || '');
    return unless exists $pending_whois{$k};
    $rest =~ s/^:// if defined $rest;
    $pending_whois{$k}{modes} = safe_utf8($rest || '');
});

Irssi::signal_add('event 330', sub {
    my ($server, $data) = @_;
    my (undef, $nick, $acct) = split(/\s+/, $data, 4);
    my $k = lc($nick || '');
    return unless exists $pending_whois{$k};
    $pending_whois{$k}{account} = safe_utf8($acct || '');
});

Irssi::signal_add('event 318', sub {
    my ($server, $data) = @_;
    my (undef, $nick) = split(/\s+/, $data, 3);
    my $k = lc($nick || '');
    return unless exists $pending_whois{$k};
    my $info = delete $pending_whois{$k};
    $info->{type} = 'whois';
    send_event($info);
});

# +e exception list (348 / 349) and +I invite exception list (346 / 347)
Irssi::signal_add('event 348', sub {
    my ($server, $data) = @_;
    my (undef, $chan, $mask) = split(/\s+/, $data, 4);
    my $k = lc($chan || '') . ':e';
    push @{$pending_mode_list{$k}}, safe_utf8($mask) if exists $pending_mode_list{$k} && defined $mask;
});

Irssi::signal_add('event 349', sub {
    my ($server, $data) = @_;
    my (undef, $chan) = split(/\s+/, $data, 3);
    my $k = lc($chan || '') . ':e';
    return unless exists $pending_mode_list{$k};
    my $items = delete $pending_mode_list{$k};
    send_event({
        type    => 'mode_list',
        network => safe_utf8($server->{tag}),
        target  => safe_utf8($chan),
        kind    => 'e',
        items   => $items,
    });
});

Irssi::signal_add('event 346', sub {
    my ($server, $data) = @_;
    my (undef, $chan, $mask) = split(/\s+/, $data, 4);
    my $k = lc($chan || '') . ':I';
    push @{$pending_mode_list{$k}}, safe_utf8($mask) if exists $pending_mode_list{$k} && defined $mask;
});

Irssi::signal_add('event 347', sub {
    my ($server, $data) = @_;
    my (undef, $chan) = split(/\s+/, $data, 3);
    my $k = lc($chan || '') . ':I';
    return unless exists $pending_mode_list{$k};
    my $items = delete $pending_mode_list{$k};
    send_event({
        type    => 'mode_list',
        network => safe_utf8($server->{tag}),
        target  => safe_utf8($chan),
        kind    => 'I',
        items   => $items,
    });
});

# --- Irssi Signal Handlers ---

Irssi::signal_add_last('message public', sub {
    my ($server, $msg, $nick, $address, $target) = @_;
    my $text = safe_utf8($msg);
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => safe_utf8($target),
        nick         => safe_utf8($nick),
        text         => $text,
        kind         => 'msg',
        is_pm        => JSON::PP::false,
        is_highlight => is_highlight($server, $text) ? JSON::PP::true : JSON::PP::false,
        ts           => now_ms(),
    });
});

Irssi::signal_add_last('message own_public', sub {
    my ($server, $msg, $target) = @_;
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => safe_utf8($target),
        nick         => safe_utf8($server->{nick}),
        text         => safe_utf8($msg),
        kind         => 'own',
        is_pm        => JSON::PP::false,
        is_highlight => JSON::PP::false,
        ts           => now_ms(),
    });
});

Irssi::signal_add_last('message private', sub {
    my ($server, $msg, $nick, $address) = @_;
    my $key = lc($server->{tag} . '|' . $nick);
    my $is_otr = (($otr_state{$key} || 'off') ne 'off') ? 1 : 0;
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => safe_utf8($nick),
        nick         => safe_utf8($nick),
        text         => safe_utf8($msg),
        kind         => 'msg',
        is_pm        => JSON::PP::true,
        is_highlight => JSON::PP::true,
        is_otr       => $is_otr ? JSON::PP::true : JSON::PP::false,
        ts           => now_ms(),
    });
});

Irssi::signal_add_last('message own_private', sub {
    my ($server, $msg, $target, $orig_target) = @_;
    my $key = lc($server->{tag} . '|' . $target);
    my $is_otr = (($otr_state{$key} || 'off') ne 'off') ? 1 : 0;
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => safe_utf8($target),
        nick         => safe_utf8($server->{nick}),
        text         => safe_utf8($msg),
        kind         => 'own',
        is_pm        => JSON::PP::true,
        is_highlight => JSON::PP::false,
        is_otr       => $is_otr ? JSON::PP::true : JSON::PP::false,
        ts           => now_ms(),
    });
});

# Detect OTR state transitions AND forward local script/command output (e.g. /ppl, /n, /autoop_show)
Irssi::signal_add_last('print text', sub {
    my ($dest, $text, $stripped) = @_;
    return unless $dest && defined $stripped;
    my $clean = safe_utf8($stripped);
    $clean =~ s/\r?\n$//;
    return unless $clean =~ /\S/;

    my $srv = $dest->{server};
    my $tgt = $dest->{target};
    if ((!$srv || !$tgt) && defined $dest->{window}) {
        my $active = $dest->{window}->{active};
        $srv ||= $active->{server} if $active;
        $tgt ||= $active->{name} if $active;
    }

    if ($srv && $tgt && $clean =~ /OTR/i) {
        my $key = lc($srv->{tag} . '|' . $tgt);
        my $new_state;
        if ($clean =~ /Gone secure|authenticated|trusted/i && $clean !~ /unverified|not been authenticated/i) {
            $new_state = 'encrypted';
        } elsif ($clean =~ /Gone unverified|unverified|OTR session started/i) {
            $new_state = 'unverified';
        } elsif ($clean =~ /Gone insecure|Ended OTR|closed|finished/i) {
            $new_state = 'off';
        }

        if (defined $new_state) {
            $otr_state{$key} = $new_state;
            send_event({
                type    => 'otr_status',
                network => safe_utf8($srv->{tag}),
                target  => safe_utf8($tgt),
                state   => $new_state,
            });
        }
        if ($clean =~ /fingerprint|context|auth/i) {
            send_event({
                type    => 'otr_info',
                network => safe_utf8($srv->{tag}),
                target  => safe_utf8($tgt),
                text    => $clean,
            });
        }
        return;
    }

    # Forward local command/script output (e.g. /ppl, /n, /names, /autoop_show)
    my $lvl = $dest->{level} || 0;
    my $want_mask = (
        Irssi::MSGLEVEL_CLIENTCRAP()
        | Irssi::MSGLEVEL_CLIENTNOTICE()
        | Irssi::MSGLEVEL_CLIENTERROR()
        | Irssi::MSGLEVEL_CRAP()
    );
    my $skip_mask = (
        Irssi::MSGLEVEL_PUBLIC()
        | Irssi::MSGLEVEL_MSGS()
        | Irssi::MSGLEVEL_NOTICES()
        | Irssi::MSGLEVEL_JOINS()
        | Irssi::MSGLEVEL_PARTS()
        | Irssi::MSGLEVEL_QUITS()
        | Irssi::MSGLEVEL_NICKS()
        | Irssi::MSGLEVEL_MODES()
        | Irssi::MSGLEVEL_KICKS()
        | Irssi::MSGLEVEL_TOPICS()
        | Irssi::MSGLEVEL_ACTIONS()
    );
    return unless ($lvl & $want_mask) && !($lvl & $skip_mask);
    # Avoid duplicating irssi_bridge status chatter or join-sync banners we already emit
    return if $clean =~ /\[irssi_bridge\]/i;
    return if $clean =~ /^Irssi:\s+Join to\s+/i;
    return if $clean =~ /^Irssi:\s+\S+:\s+Total of\s+\d+\s+nicks/i;

    return unless $srv && $tgt;
    my $is_pm = (substr($tgt, 0, 1) =~ /[#&+!]/) ? 0 : 1;
    send_event({
        type         => 'message',
        network      => safe_utf8($srv->{tag}),
        target       => safe_utf8($tgt),
        nick         => '*',
        text         => $clean,
        kind         => 'event',
        is_pm        => $is_pm ? JSON::PP::true : JSON::PP::false,
        is_highlight => JSON::PP::false,
        ts           => now_ms(),
    });
});

Irssi::signal_add_last('message irc action', sub {
    my ($server, $msg, $nick, $address, $target) = @_;
    my $text = safe_utf8($msg);
    my $is_pm = (substr($target, 0, 1) =~ /[#&+!]/) ? 0 : 1;
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => safe_utf8($is_pm ? $nick : $target),
        nick         => safe_utf8($nick),
        text         => $text,
        kind         => 'action',
        is_pm        => $is_pm ? JSON::PP::true : JSON::PP::false,
        is_highlight => ($is_pm || is_highlight($server, $text)) ? JSON::PP::true : JSON::PP::false,
        ts           => now_ms(),
    });
});

Irssi::signal_add_last('message irc own_action', sub {
    my ($server, $msg, $target) = @_;
    my $is_pm = (substr($target, 0, 1) =~ /[#&+!]/) ? 0 : 1;
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => safe_utf8($target),
        nick         => safe_utf8($server->{nick}),
        text         => safe_utf8($msg),
        kind         => 'own_action',
        is_pm        => $is_pm ? JSON::PP::true : JSON::PP::false,
        is_highlight => JSON::PP::false,
        ts           => now_ms(),
    });
});

Irssi::signal_add_last('message irc notice', sub {
    my ($server, $msg, $nick, $address, $target) = @_;
    return unless defined $nick && length $nick;
    # Skip server host notices (e.g. sasl.irc.atw.hu TLS/cloak notices) so they don't open fake PMs
    return if index($nick, '.') >= 0;
    return if defined $server->{address} && lc($nick) eq lc($server->{address});
    return if defined $server->{real_address} && lc($nick) eq lc($server->{real_address});
    my $is_pm = (!defined $target || substr($target, 0, 1) !~ /[#&+!]/) ? 1 : 0;
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => safe_utf8($is_pm ? $nick : $target),
        nick         => safe_utf8($nick),
        text         => safe_utf8($msg),
        kind         => 'notice',
        is_pm        => $is_pm ? JSON::PP::true : JSON::PP::false,
        is_highlight => JSON::PP::false,
        ts           => now_ms(),
    });
});

Irssi::signal_add_last('message irc own_notice', sub {
    my ($server, $msg, $target) = @_;
    my $is_pm = (!defined $target || substr($target, 0, 1) !~ /[#&+!]/) ? 1 : 0;
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => safe_utf8($target),
        nick         => safe_utf8($server->{nick}),
        text         => safe_utf8($msg),
        kind         => 'notice',
        is_pm        => $is_pm ? JSON::PP::true : JSON::PP::false,
        is_highlight => JSON::PP::false,
        ts           => now_ms(),
    });
});

Irssi::signal_add_last('message topic', sub {
    my ($server, $channel, $topic, $nick, $address) = @_;
    my $clean_topic = safe_utf8($topic);
    my $clean_nick  = safe_utf8($nick);
    send_event({
        type    => 'topic',
        network => safe_utf8($server->{tag}),
        target  => safe_utf8($channel),
        topic   => $clean_topic,
        by      => $clean_nick,
        ts      => now_ms(),
    });
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => safe_utf8($channel),
        nick         => $clean_nick,
        text         => "zmienił(a) temat na: $clean_topic",
        kind         => 'event',
        is_pm        => JSON::PP::false,
        is_highlight => JSON::PP::false,
        ts           => now_ms(),
    });
});

Irssi::signal_add_last('message join', sub {
    my ($server, $channel, $nick, $address) = @_;
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => safe_utf8($channel),
        nick         => safe_utf8($nick),
        text         => 'dołączył(a) do kanału',
        kind         => 'event',
        is_pm        => JSON::PP::false,
        is_highlight => JSON::PP::false,
        ts           => now_ms(),
    });
    if (lc($nick) eq lc($server->{nick})) {
        send_event(build_sync_payload());
    }
});

Irssi::signal_add_last('message part', sub {
    my ($server, $channel, $nick, $address, $reason) = @_;
    my $r = safe_utf8($reason);
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => safe_utf8($channel),
        nick         => safe_utf8($nick),
        text         => length($r) ? "opuścił(a) kanał ($r)" : 'opuścił(a) kanał',
        kind         => 'event',
        is_pm        => JSON::PP::false,
        is_highlight => JSON::PP::false,
        ts           => now_ms(),
    });
    if (lc($nick) eq lc($server->{nick})) {
        send_event(build_sync_payload());
    }
});

Irssi::signal_add('message quit', sub {
    my ($server, $nick, $address, $reason) = @_;
    my $r = safe_utf8($reason);
    my $n = safe_utf8($nick);
    my $tag = safe_utf8($server->{tag});
    my $txt = length($r) ? "rozłączył(a) się ($r)" : 'rozłączył(a) się';
    for my $c (Irssi::channels()) {
        next unless $c->{server} && lc($c->{server}{tag}) eq lc($tag);
        if ($c->nick_find($nick)) {
            send_event({
                type         => 'message',
                network      => $tag,
                target       => safe_utf8($c->{name}),
                nick         => $n,
                text         => $txt,
                kind         => 'event',
                is_pm        => JSON::PP::false,
                is_highlight => JSON::PP::false,
                ts           => now_ms(),
            });
        }
    }
});

Irssi::signal_add('message nick', sub {
    my ($server, $newnick, $oldnick, $address) = @_;
    my $nn  = safe_utf8($newnick);
    my $on  = safe_utf8($oldnick);
    my $tag = safe_utf8($server->{tag});
    for my $c (Irssi::channels()) {
        next unless $c->{server} && lc($c->{server}{tag}) eq lc($tag);
        if ($c->nick_find($oldnick) || $c->nick_find($newnick)) {
            send_event({
                type         => 'message',
                network      => $tag,
                target       => safe_utf8($c->{name}),
                nick         => $on,
                text         => "zmienił(a) nick na $nn",
                kind         => 'event',
                is_pm        => JSON::PP::false,
                is_highlight => JSON::PP::false,
                ts           => now_ms(),
            });
        }
    }
});

Irssi::signal_add('event mode', sub {
    my ($server, $data, $nick, $addr) = @_;
    return unless defined $data && length $data;
    my ($channel, $mode) = split(/\s+/, $data, 2);
    return unless defined $channel && substr($channel, 0, 1) =~ /[#&+!]/;
    return unless defined $mode && length $mode;
    my $m = safe_utf8($mode);
    my $n = safe_utf8($nick);
    my $tag = safe_utf8($server->{tag});
    my $label = "ustawił(a) tryb: $m";
    if ($m =~ /^\+o\s+(\S+)$/) {
        $label = "nadał(a) opa (@) dla $1";
    } elsif ($m =~ /^-o\s+(\S+)$/) {
        $label = "odebrał(a) opa (@) użytkownikowi $1";
    } elsif ($m =~ /^\+v\s+(\S+)$/) {
        $label = "nadał(a) voice (+) dla $1";
    } elsif ($m =~ /^-v\s+(\S+)$/) {
        $label = "odebrał(a) voice (+) użytkownikowi $1";
    } elsif ($m =~ /^\+h\s+(\S+)$/) {
        $label = "nadał(a) halfop (%) dla $1";
    } elsif ($m =~ /^-h\s+(\S+)$/) {
        $label = "odebrał(a) halfop (%) użytkownikowi $1";
    }
    send_event({
        type         => 'message',
        network      => $tag,
        target       => safe_utf8($channel),
        nick         => length($n) ? $n : '*',
        text         => $label,
        kind         => 'event',
        is_pm        => JSON::PP::false,
        is_highlight => JSON::PP::false,
        ts           => now_ms(),
    });
    # Push refreshed nicklist immediately so role colors & prefixes update live
    Irssi::timeout_add_once(200, sub {
        send_event(build_names_payload($tag, safe_utf8($channel)));
    }, undef);
});

Irssi::signal_add_last('message invite', sub {
    my ($server, $channel, $nick, $address) = @_;
    my $ch = safe_utf8($channel);
    my $n  = safe_utf8($nick);
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => $ch,
        nick         => $n,
        text         => "zaprosił(a) Cię na kanał $ch",
        kind         => 'notice',
        is_pm        => JSON::PP::true,
        is_highlight => JSON::PP::true,
        ts           => now_ms(),
    });
});

Irssi::signal_add_last('ctcp reply', sub {
    my ($server, $args, $nick, $addr, $target) = @_;
    send_event({
        type    => 'ctcp_reply',
        network => safe_utf8($server->{tag}),
        nick    => safe_utf8($nick),
        reply   => safe_utf8($args),
        ts      => now_ms(),
    });
});

Irssi::signal_add_last('message kick', sub {
    my ($server, $channel, $nick, $kicker, $address, $reason) = @_;
    my $r = safe_utf8($reason);
    my $k = safe_utf8($kicker);
    send_event({
        type         => 'message',
        network      => safe_utf8($server->{tag}),
        target       => safe_utf8($channel),
        nick         => safe_utf8($nick),
        text         => "wyrzucony(a) przez $k" . (length($r) ? " ($r)" : ''),
        kind         => 'event',
        is_pm        => JSON::PP::false,
        is_highlight => JSON::PP::false,
        ts           => now_ms(),
    });
});

Irssi::signal_add_last('query created', sub {
    send_event(build_sync_payload());
});

Irssi::signal_add_last('query destroyed', sub {
    send_event(build_sync_payload());
});

Irssi::signal_add_last('channel destroyed', sub {
    send_event(build_sync_payload());
});

Irssi::signal_add_last('dcc request', sub {
    my ($dcc, $sendaddr) = @_;
    return unless $dcc && ($dcc->{type} || '') eq 'GET';
    my $srv = $dcc->{server};
    my $tag = $srv ? safe_utf8($srv->{tag}) : '';
    send_event({
        type    => 'dcc_offer',
        network => $tag,
        nick    => safe_utf8($dcc->{nick} || ''),
        file    => safe_utf8($dcc->{arg} || ''),
        size    => ($dcc->{size} || 0) + 0,
        ip      => safe_utf8($dcc->{addr} || $sendaddr || ''),
        port    => ($dcc->{port} || 0) + 0,
        ts      => now_ms(),
    });
});

Irssi::signal_add_last('dcc created', sub {
    my ($dcc) = @_;
    return unless $dcc && ($dcc->{type} || '') eq 'GET';
    my $srv = $dcc->{server};
    send_event({
        type    => 'dcc_status',
        status  => 'started',
        network => $srv ? safe_utf8($srv->{tag}) : '',
        nick    => safe_utf8($dcc->{nick} || ''),
        file    => safe_utf8($dcc->{arg} || ''),
        size    => ($dcc->{size} || 0) + 0,
        transfd => ($dcc->{transfd} || 0) + 0,
        ts      => now_ms(),
    });
});

Irssi::signal_add_last('dcc closed', sub {
    my ($dcc) = @_;
    return unless $dcc && ($dcc->{type} || '') eq 'GET';
    my $srv = $dcc->{server};
    my $size = ($dcc->{size} || 0) + 0;
    my $tx   = ($dcc->{transfd} || 0) + 0;
    my $status = ($size > 0 && $tx >= $size) ? 'done' : 'closed';
    send_event({
        type       => 'dcc_status',
        status     => $status,
        network    => $srv ? safe_utf8($srv->{tag}) : '',
        nick       => safe_utf8($dcc->{nick} || ''),
        file       => safe_utf8($dcc->{arg} || ''),
        saved_path => safe_utf8($dcc->{file} || ''),
        size       => $size,
        transfd    => $tx,
        ts         => now_ms(),
    });
});

Irssi::command_bind('bridge_status', sub {
    my $state = $sock ? "połączony ($SOCKET_PATH)" : "rozłączony (czekam na $SOCKET_PATH)";
    Irssi::print("irssi_bridge: $state");
});

connect_socket();
schedule_reconnect() unless $sock;
Irssi::print("irssi_bridge $VERSION załadowany (socket: $SOCKET_PATH)");
